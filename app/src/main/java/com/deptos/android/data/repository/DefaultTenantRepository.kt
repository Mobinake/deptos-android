package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.RenewalBaseline
import com.deptos.android.core.datastore.RenewalRecord
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.SecurityDepositEntity
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.SyncPullRequestDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.data.remote.dto.TenantWriteDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.domain.repository.TenantRepository
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

@Singleton
class DefaultTenantRepository @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val dao: TenantDao,
    private val opDao: PendingSyncOpDao,
    private val syncState: SyncStateStorage,
    private val syncTrigger: SyncTrigger,
    private val json: Json,
    private val networkMonitor: NetworkMonitor,
    private val sessionTokens: SessionTokens = SessionTokens(),
) : TenantRepository {
    private val mutationMutex = Mutex()
    private val onlineMutex = Mutex()

    override fun observeTenants(query: String, status: TenantStatus?): Flow<List<Tenant>> =
        dao.observeFiltered(query.trim(), status?.wire).map { rows -> rows.map { it.toDomainBasic() } }

    override fun observeTenant(localId: String): Flow<Tenant?> =
        dao.observeFull(localId).map { it?.toDomain() }

    override suspend fun create(draft: TenantDraft): Result<Tenant> = mutationMutex.withLock {
        localCall {
            val localId = UUID.randomUUID().toString()
            val entity = draft.toEntity(
                localId = localId,
                now = nowIso(),
                syncStatus = SyncStatus.PENDING_CREATE,
            )
            val created = db.withTransaction {
                dao.replaceWithChildren(
                    entity = entity,
                    contacts = draft.toContactEntities(localId),
                    properties = draft.toPropertyEntities(localId),
                    deposits = emptyList(),
                )
                syncPropertyStatuses(db.propertyDao(), dao, draft.properties.map { it.propertyId })
                enqueue(
                    localId = localId,
                    operation = SyncOperation.CREATE,
                    payloadJson = json.encodeToString(draft.toWriteDto()),
                    idempotencyKey = UUID.randomUUID().toString(),
                )
                dao.fullByLocalId(localId)?.toDomain() ?: entity.toDomainBasic()
            }
            syncTrigger.requestSync()
            created.copy(duplicateWarning = duplicateWarning(localId, draft))
        }
    }

    override suspend fun update(localId: String, draft: TenantDraft): Result<Tenant> = mutationMutex.withLock {
        localCall {
            val updated = db.withTransaction {
                val existing = dao.fullByLocalId(localId) ?: failNotFound()
                val currentStatus = SyncStatus.fromWire(existing.tenant.syncStatus)
                val targetStatus = when (currentStatus) {
                    SyncStatus.PENDING_CREATE -> SyncStatus.PENDING_CREATE
                    SyncStatus.FAILED_CONFLICT -> SyncStatus.FAILED_CONFLICT
                    else -> SyncStatus.PENDING_UPDATE
                }
                val changed = draft.applyTo(existing.tenant).copy(
                    syncStatus = targetStatus.wire,
                    updatedAt = nowIso(),
                )
                val affectedPropertyIds = existing.properties.map { it.propertyId } + draft.properties.map { it.propertyId }
                dao.replaceEditableChildren(
                    entity = changed,
                    contacts = draft.toContactEntities(localId),
                    properties = draft.toPropertyEntities(localId),
                )
                syncPropertyStatuses(db.propertyDao(), dao, affectedPropertyIds)
                val createPayload = json.encodeToString(draft.toWriteDto())
                val delta = draft.toPatchJson(json, existing)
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
                    if (existing.tenant.serverId == null) {
                        enqueue(localId, SyncOperation.CREATE, createPayload, pending.idempotencyKey)
                    } else {
                        enqueue(localId, SyncOperation.UPDATE, patchPayload, pending.idempotencyKey)
                    }
                } else {
                    if (pending != null) opDao.deleteForLocal(localId)
                    if (existing.tenant.serverId == null) {
                        enqueue(localId, SyncOperation.CREATE, createPayload, UUID.randomUUID().toString())
                    } else {
                        enqueue(localId, SyncOperation.UPDATE, patchPayload, UUID.randomUUID().toString())
                    }
                }
                dao.fullByLocalId(localId)?.toDomain() ?: changed.toDomainBasic()
            }
            syncTrigger.requestSync()
            updated.copy(duplicateWarning = duplicateWarning(localId, draft))
        }
    }

    override suspend fun delete(localId: String): Result<Unit> = mutationMutex.withLock {
        localCall {
            db.withTransaction {
                val existing = dao.fullByLocalId(localId) ?: failNotFound()
                val affectedPropertyIds = existing.properties.map { it.propertyId }
                if (existing.tenant.serverId == null) {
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
                    dao.deleteByLocalId(localId)
                }
                syncPropertyStatuses(db.propertyDao(), dao, affectedPropertyIds)
            }
            syncTrigger.requestSync()
        }
    }

    override suspend fun retryConflict(localId: String): Result<Unit> = mutationMutex.withLock {
        localCall {
            db.withTransaction {
                val existing = dao.fullByLocalId(localId) ?: failNotFound()
                val ops = opDao.opsForLocal(localId)
                val pending = ops.lastOrNull()
                if (pending == null) {
                    val operation = if (existing.tenant.serverId == null) SyncOperation.CREATE else SyncOperation.UPDATE
                    val status = if (existing.tenant.serverId == null) {
                        SyncStatus.PENDING_CREATE
                    } else {
                        SyncStatus.PENDING_UPDATE
                    }
                    dao.upsert(existing.tenant.copy(syncStatus = status.wire))
                    enqueue(
                        localId = localId,
                        operation = operation,
                        payloadJson = json.encodeToString(existing.toWriteDto()),
                        idempotencyKey = UUID.randomUUID().toString(),
                    )
                } else if (pending.operation == SyncOperation.DELETE.wire) {
                    opDao.update(pending.copy(retryCount = 0, lastError = null))
                    dao.deleteByLocalId(localId)
                    syncPropertyStatuses(db.propertyDao(), dao, existing.properties.map { it.propertyId })
                } else {
                    val status = if (existing.tenant.serverId == null) {
                        SyncStatus.PENDING_CREATE
                    } else {
                        SyncStatus.PENDING_UPDATE
                    }
                    dao.upsert(existing.tenant.copy(syncStatus = status.wire))
                    val createOp = ops.firstOrNull { it.operation == SyncOperation.CREATE.wire }
                    if (createOp != null && existing.tenant.serverId == null) {
                        opDao.deleteUpdatesForLocal(localId)
                        opDao.replacePayload(createOp.id, json.encodeToString(existing.toWriteDto()))
                    } else {
                        opDao.update(pending.copy(retryCount = 0, lastError = null))
                    }
                }
            }
            syncTrigger.requestSync()
        }
    }

    override suspend fun discardLocalChange(localId: String): Result<Unit> = mutationMutex.withLock {
        localCall {
            val existing = dao.fullByLocalId(localId) ?: failNotFound()
            val serverId = existing.tenant.serverId
            if (serverId == null) {
                val propertyIds = existing.properties.map { it.propertyId }
                db.withTransaction {
                    opDao.deleteForLocal(localId)
                    dao.deleteByLocalId(localId)
                    syncPropertyStatuses(db.propertyDao(), dao, propertyIds)
                }
                return@localCall
            }
            val remote = api.getTenant(serverId)
            db.withTransaction {
                opDao.deleteForLocal(localId)
                val priorPropertyIds = existing.properties.map { it.propertyId }
                dao.replaceWithChildren(
                    entity = remote.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED),
                    contacts = remote.toContactEntities(localId),
                    properties = remote.toPropertyEntities(localId),
                    deposits = remote.toDepositEntities(localId),
                )
                syncPropertyStatuses(
                    db.propertyDao(),
                    dao,
                    priorPropertyIds + remote.properties.map { it.propertyId },
                )
            }
        }
    }

    override suspend fun addDeposit(
        tenantLocalId: String,
        draft: SecurityDepositDraft,
        idempotencyKey: String?,
    ): Result<SecurityDeposit> = onlineMutex.withLock {
        localCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            val key = idempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val serverId = mutationMutex.withLock {
                val existing = dao.byLocalId(tenantLocalId) ?: failNotFound()
                existing.serverId
                    ?: throw ApiFailure.Validation("El inquilino debe sincronizarse antes de registrar depósitos")
            }
            ensureOnlineSession(sessionId, generation)
            val dto = try {
                api.addDeposit(serverId, key, draft.toCreateDto())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                throw mapOnlineFailure(error, "Se necesita conexión para registrar depósitos")
            }
            val fresh = if (onlineSessionActive(sessionId, generation)) {
                try {
                    api.getTenant(serverId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }
            mutationMutex.withLock {
                val applied = db.withTransaction {
                    if (!onlineSessionActive(sessionId, generation)) return@withTransaction false
                    val current = dao.fullByLocalId(tenantLocalId) ?: failNotFound()
                    if (fresh != null) {
                        dao.upsert(current.tenant.copy(depositBalance = fresh.depositBalance))
                        dao.deleteDepositsFor(tenantLocalId)
                        dao.insertDeposits(fresh.toDepositEntities(tenantLocalId))
                    } else if (dao.depositsFor(tenantLocalId).none { it.serverId == dto.id }) {
                        dao.insertDeposit(dto.toEntity(tenantLocalId))
                        val balance = computeBalance(dao.depositsFor(tenantLocalId))
                        dao.upsert(current.tenant.copy(depositBalance = balance, updatedAt = nowIso()))
                    }
                    db.localMetaDao().bump(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                    true
                }
                if (!applied) throw ApiFailure.Unauthorized("Sesión inválida")
            }
            dto.toDomain()
        }
    }

    override suspend fun renew(tenantLocalId: String): Result<Tenant> = onlineMutex.withLock {
        localCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            val snapshot = mutationMutex.withLock {
                val existing = dao.fullByLocalId(tenantLocalId) ?: failNotFound()
                val currentStatus = SyncStatus.fromWire(existing.tenant.syncStatus)
                val pending = opDao.latestForLocal(tenantLocalId)
                if (pending != null || currentStatus != SyncStatus.SYNCED) {
                    throw ApiFailure.Validation(
                        "Hay cambios pendientes de sincronizar el inquilino antes de renovar",
                        "TENANT_PENDING_CHANGES",
                    )
                }
                val serverId = existing.tenant.serverId
                    ?: throw ApiFailure.Validation("El inquilino debe sincronizarse antes de renovar")
                RenewalSnapshot(
                    serverId = serverId,
                    status = existing.tenant.syncStatus,
                    updatedAt = existing.tenant.updatedAt,
                    endDate = existing.tenant.endDate,
                )
            }
            ensureOnlineSession(sessionId, generation)
            val existingRecord = syncState.renewalRecord(tenantLocalId)
            val key: String
            val baseline: RenewalBaseline?
            if (existingRecord == null) {
                key = UUID.randomUUID().toString()
                baseline = RenewalBaseline(endDate = snapshot.endDate, updatedAt = snapshot.updatedAt)
                syncState.saveRenewalRecord(
                    tenantLocalId,
                    RenewalRecord(key = key, baseline = baseline),
                )
            } else {
                key = existingRecord.key
                baseline = existingRecord.baseline
            }
            ensureOnlineSession(sessionId, generation)
            val result = try {
                val httpResponse = api.renewTenant(snapshot.serverId, key)
                if (!httpResponse.isSuccessful) throw HttpException(httpResponse)
                val body = httpResponse.body() ?: throw ApiFailure.Server(httpResponse.code(), null)
                val replayed = httpResponse.headers()["Idempotent-Replayed"]
                    ?.trim()
                    ?.equals("true", ignoreCase = true) == true
                RenewalHttpResult(dto = body, replayed = replayed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val rawFailure = error.toApiFailure()
                throw if (rawFailure is ApiFailure.Network) {
                    ApiFailure.Validation("Se necesita conexión para renovar")
                } else {
                    rawFailure
                }
            }
            val dto = result.dto
            val replayed = result.replayed
            mutationMutex.withLock {
                val applied = db.withTransaction {
                    if (!onlineSessionActive(sessionId, generation)) return@withTransaction false
                    val latest = dao.fullByLocalId(tenantLocalId) ?: failNotFound()
                    val pendingNow = opDao.latestForLocal(tenantLocalId)
                    if (baseline == null) {
                        dao.upsert(
                            latest.tenant.copy(
                                serverId = dto.id,
                                renewalCount = dto.renewalCount,
                                lastRenewedAt = dto.lastRenewedAt,
                            ),
                        )
                    } else {
                        val localEdited = pendingNow != null ||
                            latest.tenant.updatedAt != baseline.updatedAt ||
                            latest.tenant.endDate != baseline.endDate ||
                            latest.tenant.syncStatus != snapshot.status ||
                            SyncStatus.fromWire(latest.tenant.syncStatus) != SyncStatus.SYNCED
                        if (localEdited) {
                            val userChangedEndDate = latest.tenant.endDate != baseline.endDate
                            val targetEndDate = if (replayed && userChangedEndDate) {
                                latest.tenant.endDate
                            } else {
                                dto.endDate
                            }
                            dao.upsert(
                                latest.tenant.copy(
                                    serverId = dto.id,
                                    renewalCount = dto.renewalCount,
                                    lastRenewedAt = dto.lastRenewedAt,
                                    endDate = targetEndDate,
                                ),
                            )
                        } else {
                            dao.replaceWithChildren(
                                entity = dto.toEntity(localId = tenantLocalId, syncStatus = SyncStatus.SYNCED),
                                contacts = dto.toContactEntities(tenantLocalId),
                                properties = dto.toPropertyEntities(tenantLocalId),
                                deposits = dto.toDepositEntities(tenantLocalId),
                            )
                            opDao.deleteForLocal(tenantLocalId)
                            syncPropertyStatuses(
                                db.propertyDao(),
                                dao,
                                latest.properties.map { it.propertyId } + dto.properties.map { it.propertyId },
                            )
                        }
                    }
                    db.localMetaDao().bump(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                    db.localMetaDao().bump(LocalMetaKeys.TENANT_RENEWAL_EPOCH)
                    true
                }
                if (!applied) throw ApiFailure.Unauthorized("Sesión inválida")
                syncState.clearRenewalKey(tenantLocalId)
                dao.fullByLocalId(tenantLocalId)?.toDomain()
                    ?: dto.toEntity(localId = tenantLocalId, syncStatus = SyncStatus.SYNCED).toDomainBasic()
            }
        }
    }

    override suspend fun terminate(
        tenantLocalId: String,
        draft: TenantTerminationDraft,
        idempotencyKey: String?,
    ): Result<TenantTerminationResult> = onlineMutex.withLock {
        localCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            ensureOnlineSession(sessionId, generation)

            if (!networkMonitor.currentOnline()) {
                throw ApiFailure.Validation(OFFLINE_TERMINATE_MESSAGE, OFFLINE_TERMINATE_CODE)
            }

            val dateTrimmed = draft.terminationDate.trim()
            val parsedTermination = if (DATE_REGEX.matches(dateTrimmed)) {
                runCatching { LocalDate.parse(dateTrimmed) }.getOrNull()
            } else {
                null
            } ?: throw ApiFailure.Validation("Fecha de terminación inválida (AAAA-MM-DD).")

            val refundTrimmed = draft.refundDepositAmount?.trim().orEmpty()
            if (refundTrimmed.isNotEmpty()) {
                val parsedRefund = refundTrimmed.toBigDecimalOrNull()
                if (parsedRefund == null || parsedRefund < BigDecimal.ZERO) {
                    throw ApiFailure.Validation("Importe de devolución de depósito inválido.")
                }
            }

            val serverId = mutationMutex.withLock {
                val existing = dao.fullByLocalId(tenantLocalId) ?: failNotFound()
                val sid = existing.tenant.serverId
                    ?: throw ApiFailure.Validation(
                        "El inquilino debe sincronizarse antes de terminar el contrato",
                    )
                val parsedBegin = runCatching { LocalDate.parse(existing.tenant.beginDate) }.getOrNull()
                if (parsedBegin != null && parsedTermination.isBefore(parsedBegin)) {
                    throw ApiFailure.Validation(
                        "La fecha de terminación no puede ser anterior al inicio del contrato.",
                    )
                }
                sid
            }

            ensureOnlineSession(sessionId, generation)
            val key = idempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val response = try {
                api.terminateTenant(serverId, key, draft.toTerminateRequest())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val mapped = error.toApiFailure()
                if (mapped is ApiFailure.Network) {
                    throw ApiFailure.Validation(OFFLINE_TERMINATE_MESSAGE, OFFLINE_TERMINATE_CODE)
                }
                throw mapped
            }

            mutationMutex.withLock {
                val applied = db.withTransaction {
                    if (!onlineSessionActive(sessionId, generation)) return@withTransaction false
                    dao.replaceWithChildren(
                        entity = response.tenant.toEntity(
                            localId = tenantLocalId,
                            syncStatus = SyncStatus.SYNCED,
                        ),
                        contacts = response.tenant.toContactEntities(tenantLocalId),
                        properties = response.tenant.toPropertyEntities(tenantLocalId),
                        deposits = response.tenant.toDepositEntities(tenantLocalId),
                    )
                    opDao.deleteForLocal(tenantLocalId)

                    val propertyDao = db.propertyDao()
                    for (released in response.releasedProperties) {
                        val property = propertyDao.byServerId(released.propertyId) ?: continue
                        val isSynced = SyncStatus.fromWire(property.syncStatus) == SyncStatus.SYNCED
                        val nextUpdatedAt = if (isSynced && response.tenant.updatedAt.isNotBlank()) {
                            response.tenant.updatedAt
                        } else {
                            property.updatedAt
                        }
                        if (property.status != released.status || property.updatedAt != nextUpdatedAt) {
                            propertyDao.upsert(
                                property.copy(
                                    status = released.status,
                                    updatedAt = nextUpdatedAt,
                                ),
                            )
                        }
                    }

                    val releasedIds = response.releasedProperties.map { it.propertyId }.toSet()
                    val remainingIds = response.tenant.properties
                        .map { it.propertyId }
                        .filterNot { it in releasedIds }
                    syncPropertyStatuses(propertyDao, dao, remainingIds)

                    val rentDao = db.rentDao()
                    rentDao.deleteFutureRentsForTenant(
                        tenantId = response.tenant.id,
                        terminationDate = response.settlement.terminationDate,
                    )
                    rentDao.clampEndedRentsForTenant(
                        tenantId = response.tenant.id,
                        terminationDate = response.settlement.terminationDate,
                    )
                    rentDao.invalidateDetailsForTenant(response.tenant.id)

                    db.localMetaDao().bump(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                    db.localMetaDao().bump(LocalMetaKeys.RENT_ONLINE_EPOCH)
                    true
                }
                if (!applied) throw ApiFailure.Unauthorized("Sesión inválida")
            }

            if (response.releasedProperties.isNotEmpty()) {
                syncState.bumpOnlineEpoch(SyncEntityType.PROPERTY)
            }
            syncTrigger.requestSync()
            response.toDomain(tenantLocalId)
        }
    }

    private suspend fun onlineSessionActive(sessionId: Long, generation: Long): Boolean =
        sessionTokens.sessionId == sessionId && syncState.generation() == generation

    private suspend fun ensureOnlineSession(sessionId: Long, generation: Long) {
        if (!onlineSessionActive(sessionId, generation)) {
            throw ApiFailure.Unauthorized("Sesión inválida")
        }
    }

    override suspend fun pullDelta(): Result<Unit> = onlineMutex.withLock {
        localCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            val epoch = db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH)
            val since = syncState.lastSyncAt(SyncEntityType.TENANT)
            ensurePullSession(sessionId, generation)
            val response = api.syncPull(SyncPullRequestDto(since = since))
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(epoch)
            applyTenantPull(response, sessionId, generation, epoch)
        }
    }

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> =
        onlineMutex.withLock {
            localCall {
                val generation = expectedGeneration ?: syncState.generation()
                val epoch = expectedOnlineEpoch ?: db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                ensurePullSession(sessionId, generation)
                ensureOnlineEpoch(epoch)
                applyTenantPull(response, sessionId, generation, epoch)
            }
        }

    private suspend fun applyTenantPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        generation: Long,
        onlineEpoch: Long,
    ) {
        for (dto in response.tenants) {
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(onlineEpoch)
            upsertFromServer(dto, sessionId, generation, onlineEpoch)
        }
        if (response.removedTenantIds.isNotEmpty()) {
            ensurePullSession(sessionId, generation)
            ensureOnlineEpoch(onlineEpoch)
            mutationMutex.withLock {
                db.withTransaction {
                    ensurePullSession(sessionId, generation)
                    ensureOnlineEpoch(onlineEpoch)
                    response.removedTenantIds.forEach { serverId -> removePulled(serverId) }
                }
            }
        }
        ensurePullSession(sessionId, generation)
        ensureOnlineEpoch(onlineEpoch)
        if (response.serverTime.isNotBlank()) {
            syncState.setLastSyncAt(SyncEntityType.TENANT, response.serverTime, generation)
        }
    }

    private suspend fun ensurePullSession(sessionId: Long, generation: Long) {
        if (sessionTokens.sessionId != sessionId || syncState.generation() != generation) {
            throw ApiFailure.Unauthorized("Sesión inválida")
        }
    }

    private suspend fun ensureOnlineEpoch(expected: Long) {
        if (db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH) != expected) {
            throw ApiFailure.Network(IOException("Cambio online concurrente durante el pull"))
        }
    }

    override suspend fun findLocalIdByServerId(serverId: Int): String? =
        dao.byServerId(serverId)?.localId

    override suspend fun deleteCheck(serverId: Int): Result<DeleteCheck> = localCall {
        api.tenantDeleteCheck(serverId).toDomain()
    }

    override suspend fun duplicateWarning(localId: String?, draft: TenantDraft): DuplicateWarning? {
        val name = draft.name.trim()
        val taxId = draft.taxId.orEmpty().trim()
        if (name.isEmpty() && taxId.isEmpty()) return null
        val stored = try {
            dao.all()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        }
        val candidates = stored.filter { tenant ->
            tenant.localId != localId && tenant.terminationDate == null
        }
        val byName = if (name.isEmpty()) {
            emptyList()
        } else {
            candidates.filter { it.name.trim().equals(name, ignoreCase = true) }
        }
        val byTaxId = if (taxId.isEmpty()) {
            emptyList()
        } else {
            candidates.filter { it.taxId.orEmpty().trim().equals(taxId, ignoreCase = true) }
        }
        val matches = (byName + byTaxId).distinctBy { it.localId }.sortedBy { it.serverId ?: Int.MAX_VALUE }
        if (matches.isEmpty()) return null
        val fields = buildList {
            if (byName.isNotEmpty()) add("name")
            if (byTaxId.isNotEmpty()) add("tax_id")
        }
        val detail = if (fields == listOf("name")) "nombre" else "nombre o documento"
        return DuplicateWarning(
            fields = fields,
            matches = matches.map { DuplicateMatch(id = it.serverId ?: 0, name = it.name, taxId = it.taxId) },
            message = "Ya existe un inquilino activo con el mismo $detail: ${matches.first().name}.",
        )
    }

    private suspend fun upsertFromServer(
        dto: TenantDto,
        sessionId: Long,
        generation: Long,
        onlineEpoch: Long,
    ) {
        mutationMutex.withLock {
            db.withTransaction {
                ensurePullSession(sessionId, generation)
                ensureOnlineEpoch(onlineEpoch)
                if (hasPendingDelete(dto.id)) return@withTransaction
                val existing = dao.byServerId(dto.id)
                when {
                    existing == null -> {
                        val localId = UUID.randomUUID().toString()
                        dao.replaceWithChildren(
                            entity = dto.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED),
                            contacts = dto.toContactEntities(localId),
                            properties = dto.toPropertyEntities(localId),
                            deposits = dto.toDepositEntities(localId),
                        )
                        syncPropertyStatuses(db.propertyDao(), dao, dto.properties.map { it.propertyId })
                    }
                    SyncStatus.fromWire(existing.syncStatus) == SyncStatus.SYNCED -> {
                        val localId = existing.localId
                        val priorPropertyIds = dao.propertiesFor(localId).map { it.propertyId }
                        dao.replaceWithChildren(
                            entity = dto.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED),
                            contacts = dto.toContactEntities(localId),
                            properties = dto.toPropertyEntities(localId),
                            deposits = dto.toDepositEntities(localId),
                        )
                        syncPropertyStatuses(
                            db.propertyDao(),
                            dao,
                            priorPropertyIds + dto.properties.map { it.propertyId },
                        )
                    }
                    else -> syncPropertyStatuses(
                        db.propertyDao(),
                        dao,
                        dao.propertiesFor(existing.localId).map { it.propertyId },
                    )
                }
            }
        }
    }

    private suspend fun removePulled(serverId: Int) {
        val existing = dao.byServerId(serverId) ?: return
        if (SyncStatus.fromWire(existing.syncStatus) != SyncStatus.SYNCED) return
        if (opDao.latestForLocal(existing.localId) != null) return
        if (hasPendingDelete(serverId)) return
        val propertyIds = dao.propertiesFor(existing.localId).map { it.propertyId }
        dao.deleteByLocalId(existing.localId)
        syncPropertyStatuses(db.propertyDao(), dao, propertyIds)
    }

    private suspend fun hasPendingDelete(serverId: Int): Boolean =
        opDao.pendingDeletes(SyncEntityType.TENANT.wire).any { op ->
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
                entityType = SyncEntityType.TENANT.wire,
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

    private fun mapOnlineFailure(error: Throwable, offlineMessage: String): ApiFailure {
        val failure = error.toApiFailure()
        return if (failure is ApiFailure.Network) ApiFailure.Validation(offlineMessage) else failure
    }

    private fun computeBalance(deposits: List<SecurityDepositEntity>): String {
        val total = deposits.fold(BigDecimal.ZERO) { acc, deposit ->
            val amount = runCatching { BigDecimal(deposit.amount) }.getOrDefault(BigDecimal.ZERO)
            if (SecurityDepositKind.fromWire(deposit.kind) == SecurityDepositKind.REFUND) {
                acc.subtract(amount)
            } else {
                acc.add(amount)
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    private fun failNotFound(): Nothing = throw ApiFailure.NotFound("Inquilino no encontrado")

    private suspend fun <T> localCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private data class RenewalSnapshot(
        val serverId: Int,
        val status: String,
        val updatedAt: String,
        val endDate: String,
    )

    private data class RenewalHttpResult(
        val dto: TenantDto,
        val replayed: Boolean,
    )

    companion object {
        const val PAGE_LIMIT = 200
        const val OFFLINE_TERMINATE_CODE = "OFFLINE_TERMINATE_BLOCKED"
        const val OFFLINE_TERMINATE_MESSAGE =
            "Sin conexión a internet. Conéctate para terminar el contrato."
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}
