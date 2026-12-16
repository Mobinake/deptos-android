package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.repository.PropertyRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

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
        entity.toDomain()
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
            val payload = json.encodeToString(draft.toWriteDto())
            val pending = opDao.latestForLocal(localId)
            val operation = if (existing.serverId == null) SyncOperation.CREATE else SyncOperation.UPDATE
            if (pending != null && pending.operation != SyncOperation.DELETE.wire) {
                opDao.deleteById(pending.id)
                enqueue(localId, operation, payload, pending.idempotencyKey)
            } else {
                if (pending != null) opDao.deleteForLocal(localId)
                enqueue(localId, operation, payload, UUID.randomUUID().toString())
            }
            changed
        }
        syncTrigger.requestSync()
        updated.toDomain()
    }

    override suspend fun delete(localId: String): Result<Unit> = localCall {
        db.withTransaction {
            val existing = dao.byLocalId(localId) ?: failNotFound()
            opDao.deleteForLocal(localId)
            if (existing.serverId == null) {
                dao.deleteByLocalId(localId)
            } else {
                enqueue(
                    localId = localId,
                    operation = SyncOperation.DELETE,
                    payloadJson = json.encodeToString(existing.toServerDto()),
                    idempotencyKey = UUID.randomUUID().toString(),
                )
                dao.deleteByLocalId(localId)
            }
        }
        syncTrigger.requestSync()
    }

    override suspend fun retryConflict(localId: String): Result<Unit> = localCall {
        db.withTransaction {
            val existing = dao.byLocalId(localId) ?: failNotFound()
            val pending = opDao.latestForLocal(localId)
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
                opDao.update(pending.copy(retryCount = 0, lastError = null))
            }
        }
        syncTrigger.requestSync()
    }

    override suspend fun pullDelta(): Result<Unit> = localCall {
        val sessionId = sessionTokens.sessionId
        val since = syncState.lastSyncAt(SyncEntityType.PROPERTY)
        var offset = 0
        var maxUpdated: String? = null
        while (true) {
            if (sessionTokens.sessionId != sessionId) return@localCall
            val page = api.properties(limit = PAGE_LIMIT, offset = offset, updatedSince = since)
            if (sessionTokens.sessionId != sessionId) return@localCall
            page.items.forEach { dto ->
                if (sessionTokens.sessionId == sessionId) {
                    maxUpdated = maxIso(maxUpdated, dto.updatedAt)
                    upsertFromServer(dto)
                }
            }
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total) break
        }
        if (sessionTokens.sessionId == sessionId) {
            maxUpdated?.let { syncState.setLastSyncAt(SyncEntityType.PROPERTY, it) }
        }
    }

    private suspend fun upsertFromServer(dto: PropertyDto) {
        db.withTransaction {
            val existing = dao.byServerId(dto.id)
            when {
                existing == null -> dao.upsert(
                    dto.toEntity(localId = UUID.randomUUID().toString(), syncStatus = SyncStatus.SYNCED),
                )
                SyncStatus.fromWire(existing.syncStatus) == SyncStatus.SYNCED -> dao.upsert(
                    dto.toEntity(localId = existing.localId, syncStatus = SyncStatus.SYNCED),
                )
                // why: un registro con cambios locales pendientes o en conflicto no se pisa con el pull — #8
                else -> Unit
            }
        }
    }

    private suspend fun enqueue(
        localId: String,
        operation: SyncOperation,
        payloadJson: String,
        idempotencyKey: String,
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
