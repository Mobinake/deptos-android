package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.SyncPullRequestDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.repository.PropertyRepository
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Singleton
class DefaultPropertyRepository @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val dao: PropertyDao,
    private val opDao: PendingSyncOpDao,
    private val syncState: SyncStateStorage,
    private val syncTrigger: SyncTrigger,
    private val json: Json,
    private val sessionTokens: SessionTokens = SessionTokens(),
) : PropertyRepository {
    override fun observeProperties(query: String, kind: PropertyKind?): Flow<List<Property>> =
        dao.observeFiltered(query.trim(), kind?.wire).map { rows -> rows.map { it.toDomain() } }

    override fun observeProperty(localId: String): Flow<Property?> =
        dao.observeByLocalId(localId).map { it?.toDomain() }

    override suspend fun create(draft: PropertyDraft): Result<Property> = localCall {
        val entity = draft.toEntity(
            localId = UUID.randomUUID().toString(),
            now = nowIso(),
            syncStatus = SyncStatus.PENDING_CREATE,
        )
        db.withTransaction {
            dao.upsert(entity)
            enqueue(
                localId = entity.localId,
                operation = SyncOperation.CREATE,
                payloadJson = json.encodeToString(draft.toWriteDto()),
                idempotencyKey = UUID.randomUUID().toString(),
            )
        }
        syncTrigger.requestSync()
        val created = entity.toDomain()
        created.copy(duplicateWarning = duplicateWarning(created.localId, draft))
    }

    override suspend fun update(localId: String, draft: PropertyDraft): Result<Property> = localCall {
        val updated = db.withTransaction {
            val existing = dao.byLocalId(localId) ?: failNotFound()
            val currentStatus = SyncStatus.fromWire(existing.syncStatus)
            val targetStatus = when (currentStatus) {
                SyncStatus.PENDING_CREATE -> SyncStatus.PENDING_CREATE
                SyncStatus.FAILED_CONFLICT -> SyncStatus.FAILED_CONFLICT
                else -> SyncStatus.PENDING_UPDATE
            }
            val changed = draft.applyTo(existing).copy(
                syncStatus = targetStatus.wire,
                updatedAt = nowIso(),
            )
            dao.upsert(changed)
            val createPayload = json.encodeToString(draft.toWriteDto())
            val delta = draft.toPatchJson(existing)
            val ops = opDao.opsForLocal(localId)
            val createOp = ops.firstOrNull { it.operation == SyncOperation.CREATE.wire }
            val pending = ops.lastOrNull()
            val priorPatch = ops.lastOrNull { it.operation == SyncOperation.UPDATE.wire }
                ?.let { op ->
                    runCatching { json.parseToJsonElement(op.payloadJson).jsonObject }.getOrNull()
                }
            val patchPayload = json.encodeToString(
                JsonObject.serializer(),
                mergePatch(priorPatch, delta),
            )
            if (createOp != null) {
                opDao.deleteUpdatesForLocal(localId)
                if (createOp.dispatchedAt == null) {
                    opDao.replacePayload(createOp.id, createPayload)
                } else {
                    enqueue(localId, SyncOperation.UPDATE, patchPayload, UUID.randomUUID().toString())
                }
            } else if (pending != null && pending.operation != SyncOperation.DELETE.wire) {
                opDao.deleteById(pending.id)
                if (existing.serverId == null) {
                    enqueue(localId, SyncOperation.CREATE, createPayload, pending.idempotencyKey)
                } else {
                    enqueue(localId, SyncOperation.UPDATE, patchPayload, pending.idempotencyKey)
                }
            } else {
                if (pending != null) opDao.deleteForLocal(localId)
                if (existing.serverId == null) {
                    enqueue(localId, SyncOperation.CREATE, createPayload, UUID.randomUUID().toString())
                } else {
                    enqueue(localId, SyncOperation.UPDATE, patchPayload, UUID.randomUUID().toString())
                }
            }
            changed
        }
        syncTrigger.requestSync()
        val domain = updated.toDomain()
        domain.copy(duplicateWarning = duplicateWarning(localId, draft))
    }

    override suspend fun delete(localId: String): Result<Unit> = localCall {
        db.withTransaction {
            val existing = dao.byLocalId(localId) ?: failNotFound()
            if (existing.serverId == null) {
                val createOp = opDao.opsForLocal(localId)
                    .firstOrNull { it.operation == SyncOperation.CREATE.wire }
                if (createOp != null && createOp.dispatchedAt != null) {
                    opDao.deleteUpdatesForLocal(localId)
                    enqueue(
                        localId = localId,
                        operation = SyncOperation.DELETE,
                        payloadJson = json.encodeToString(existing.toServerDto()),
                        idempotencyKey = UUID.randomUUID().toString(),
                    )
                } else {
                    opDao.deleteForLocal(localId)
                }
                dao.deleteByLocalId(localId)
            } else {
                opDao.deleteForLocal(localId)
                enqueue(
                    localId = localId,
                    operation = SyncOperation.DELETE,
                    payloadJson = json.encodeToString(existing.toServerDto()),
                    idempotencyKey = UUID.randomUUID().toString(),
                )
                if (existing.type == PropertyKind.BUILDING.wire && existing.serverId != null) {
                    dao.clearParentId(existing.serverId)
                }
                dao.deleteByLocalId(localId)
            }
        }
        syncTrigger.requestSync()
    }

    override suspend fun retryConflict(localId: String): Result<Unit> = localCall {
        db.withTransaction {
            val existing = dao.byLocalId(localId) ?: failNotFound()
            val ops = opDao.opsForLocal(localId)
            val pending = ops.lastOrNull()
            if (pending == null) {
                val operation = if (existing.serverId == null) SyncOperation.CREATE else SyncOperation.UPDATE
                val status = if (existing.serverId == null) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE
                dao.upsert(existing.copy(syncStatus = status.wire))
                enqueue(
                    localId = localId,
                    operation = operation,
                    payloadJson = json.encodeToString(existing.toWriteDto()),
                    idempotencyKey = UUID.randomUUID().toString(),
                )
            } else if (pending.operation == SyncOperation.DELETE.wire) {
                opDao.update(pending.copy(retryCount = 0, lastError = null))
                dao.deleteByLocalId(localId)
            } else {
                val status = if (existing.serverId == null) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE
                dao.upsert(existing.copy(syncStatus = status.wire))
                val createOp = ops.firstOrNull { it.operation == SyncOperation.CREATE.wire }
                if (createOp != null && existing.serverId == null) {
                    opDao.deleteUpdatesForLocal(localId)
                    opDao.replacePayload(createOp.id, json.encodeToString(existing.toWriteDto()))
                } else {
                    opDao.update(pending.copy(retryCount = 0, lastError = null))
                }
            }
        }
        syncTrigger.requestSync()
    }

    override suspend fun discardLocalChange(localId: String): Result<Unit> = localCall {
        val existing = dao.byLocalId(localId) ?: failNotFound()
        val serverId = existing.serverId
        if (serverId == null) {
            db.withTransaction {
                opDao.deleteForLocal(localId)
                dao.deleteByLocalId(localId)
            }
            return@localCall
        }
        val remote = api.getProperty(serverId)
        db.withTransaction {
            opDao.deleteForLocal(localId)
            dao.upsert(remote.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED))
        }
    }

    override suspend fun pullDelta(): Result<Unit> = localCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        val epoch = syncState.onlineEpoch(SyncEntityType.PROPERTY)
        val since = syncState.lastSyncAt(SyncEntityType.PROPERTY)
        ensurePullSession(sessionId, generation)
        val response = api.syncPull(SyncPullRequestDto(since = since))
        ensurePullSession(sessionId, generation)
        ensureOnlineEpoch(epoch)
        applyPropertyPull(response, sessionId, generation, epoch)
    }

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = localCall {
        val generation = expectedGeneration ?: syncState.generation()
        val epoch = expectedOnlineEpoch ?: syncState.onlineEpoch(SyncEntityType.PROPERTY)
        ensurePullSession(sessionId, generation)
        ensureOnlineEpoch(epoch)
        applyPropertyPull(response, sessionId, generation, epoch)
    }

    override suspend fun findLocalIdByServerId(serverId: Int): String? =
        dao.byServerId(serverId)?.localId

    override suspend fun deleteCheck(serverId: Int): Result<DeleteCheck> = localCall {
        api.propertyDeleteCheck(serverId).toDomain()
    }

    override suspend fun duplicateWarning(localId: String?, draft: PropertyDraft): DuplicateWarning? {
        val name = draft.name.trim()
        if (name.isEmpty()) return null
        val matches = dao.all().filter { property ->
            property.localId != localId && property.name.trim().equals(name, ignoreCase = true)
        }
        if (matches.isEmpty()) return null
        return DuplicateWarning(
            fields = listOf("name"),
            matches = matches.map { DuplicateMatch(id = it.serverId ?: 0, name = it.name) },
        )
    }

    private suspend fun applyPropertyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        generation: Long,
        onlineEpoch: Long,
    ) {
        for (dto in response.properties) {
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(onlineEpoch)
            upsertFromServer(dto, sessionId, generation, onlineEpoch)
        }
        if (response.removedPropertyIds.isNotEmpty()) {
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(onlineEpoch)
            db.withTransaction {
                ensurePullSession(sessionId, generation)
                ensureOnlineEpoch(onlineEpoch)
                response.removedPropertyIds.forEach { serverId -> removePulled(serverId) }
            }
        }
        ensurePullSession(sessionId, generation)
        ensureOnlineEpoch(onlineEpoch)
        if (response.serverTime.isNotBlank()) {
            syncState.setLastSyncAt(SyncEntityType.PROPERTY, response.serverTime, generation)
        }
    }

    private suspend fun upsertFromServer(
        dto: PropertyDto,
        sessionId: Long,
        generation: Long,
        onlineEpoch: Long,
    ) {
        db.withTransaction {
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(onlineEpoch)
            if (hasPendingDelete(dto.id)) return@withTransaction
            val existing = dao.byServerId(dto.id)
            when {
                existing == null -> dao.upsert(
                    dto.toEntity(localId = UUID.randomUUID().toString(), syncStatus = SyncStatus.SYNCED),
                )
                SyncStatus.fromWire(existing.syncStatus) == SyncStatus.SYNCED -> dao.upsert(
                    dto.toEntity(localId = existing.localId, syncStatus = SyncStatus.SYNCED),
                )
                else -> if (existing.status != dto.status) {
                    dao.upsert(existing.copy(status = dto.status))
                }
            }
        }
    }

    private suspend fun ensurePullSession(sessionId: Long, generation: Long) {
        if (sessionTokens.sessionId != sessionId || syncState.generation() != generation) {
            throw ApiFailure.Unauthorized("Sesión inválida")
        }
    }

    private suspend fun ensureOnlineEpoch(expected: Long) {
        if (syncState.onlineEpoch(SyncEntityType.PROPERTY) != expected) {
            throw ApiFailure.Network(IOException("Cambio online concurrente durante el pull"))
        }
    }

    private suspend fun removePulled(serverId: Int) {
        val existing = dao.byServerId(serverId) ?: return
        if (SyncStatus.fromWire(existing.syncStatus) != SyncStatus.SYNCED) return
        if (opDao.latestForLocal(existing.localId) != null) return
        if (hasPendingDelete(serverId)) return
        dao.deleteByLocalId(existing.localId)
    }

    private suspend fun hasPendingDelete(serverId: Int): Boolean =
        opDao.pendingDeletes(SyncEntityType.PROPERTY.wire).any { op ->
            op.serverId == serverId || payloadId(op.payloadJson) == serverId
        }

    private fun payloadId(payloadJson: String): Int? = runCatching {
        json.parseToJsonElement(payloadJson).jsonObject["id"]?.jsonPrimitive?.intOrNull
    }.getOrNull()

    private suspend fun enqueue(
        localId: String,
        operation: SyncOperation,
        payloadJson: String,
        idempotencyKey: String,
        serverId: Int? = null,
    ) {
        opDao.insert(
            PendingSyncOpEntity(
                localId = localId,
                entityType = SyncEntityType.PROPERTY.wire,
                operation = operation.wire,
                payloadJson = payloadJson,
                idempotencyKey = idempotencyKey,
                retryCount = 0,
                lastError = null,
                createdAt = System.currentTimeMillis(),
                serverId = serverId,
            ),
        )
    }

    private fun failNotFound(): Nothing =
        throw com.deptos.android.core.network.ApiFailure.NotFound("Propiedad no encontrada")

    private suspend fun <T> localCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private companion object {
        const val PAGE_LIMIT = 200
    }
}
