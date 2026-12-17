package com.deptos.android.core.sync

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.LeaseWriteDto
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.PropertyWriteDto
import com.deptos.android.data.remote.dto.SyncPullRequestDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.data.remote.dto.TenantWriteDto
import com.deptos.android.data.repository.syncPropertyStatuses
import com.deptos.android.data.repository.toContactEntities
import com.deptos.android.data.repository.toDepositEntities
import com.deptos.android.data.repository.toEntity
import com.deptos.android.data.repository.toPropertyEntities
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.repository.DashboardRepository
import com.deptos.android.domain.repository.DocumentRepository
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RentRepository
import com.deptos.android.domain.repository.TemplateRepository
import com.deptos.android.domain.repository.TenantRepository
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

@Singleton
class SyncEngine @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val propertyDao: PropertyDao,
    private val leaseDao: LeaseDao,
    private val tenantDao: TenantDao,
    private val opDao: PendingSyncOpDao,
    private val propertyRepository: PropertyRepository,
    private val leaseRepository: LeaseRepository,
    private val tenantRepository: TenantRepository,
    private val rentRepository: RentRepository,
    private val dashboardRepository: DashboardRepository,
    private val templateRepository: TemplateRepository,
    private val documentRepository: DocumentRepository,
    private val json: Json,
    private val sessionTokens: SessionTokens = SessionTokens(),
    private val syncState: SyncStateStorage? = null,
) {
    private val syncMutex = Mutex()

    /** Devuelve `true` cuando WorkManager debe reintentar con backoff. */
    suspend fun sync(): Boolean = syncMutex.withLock {
        try {
            val syncSessionId = sessionTokens.sessionId
            if (pushPending(syncSessionId)) return@withLock true
            if (!sessionActive(syncSessionId)) return@withLock false
            val state = syncState
            val retry = if (state != null) {
                val generation = state.generation()
                val propertyCursor = state.lastSyncAt(SyncEntityType.PROPERTY)
                val leaseCursor = state.lastSyncAt(SyncEntityType.LEASE)
                val tenantCursor = state.lastSyncAt(SyncEntityType.TENANT)
                if (propertyCursor == leaseCursor && leaseCursor == tenantCursor) {
                    val epochs = OnlineEpochs(
                        property = state.onlineEpoch(SyncEntityType.PROPERTY),
                        lease = state.onlineEpoch(SyncEntityType.LEASE),
                        tenant = db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH),
                        rent = db.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH),
                    )
                    pullSnapshot(syncSessionId, propertyCursor, generation, epochs)
                } else {
                    pullDeltaAll(syncSessionId)
                }
            } else {
                pullDeltaAll(syncSessionId)
            }
            if (!retry) refreshDashboardCache()
            retry
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            true
        }
    }

    private suspend fun pullDeltaAll(syncSessionId: Long): Boolean {
        val propertyPull = propertyRepository.pullDelta()
        if (!sessionActive(syncSessionId)) return false
        val leasePull = leaseRepository.pullDelta()
        if (!sessionActive(syncSessionId)) return false
        val tenantPull = tenantRepository.pullDelta()
        if (!sessionActive(syncSessionId)) return false
        val failures = listOfNotNull(
            propertyPull.exceptionOrNull(),
            leasePull.exceptionOrNull(),
            tenantPull.exceptionOrNull(),
        )
        return failures.any { isRetryable(it.toApiFailure()) }
    }

    /**
     * El cache del dashboard (summary, todos y actividad del año) se refresca al cerrar un
     * sync exitoso. Es best-effort: si falla, el próximo refresh/sync lo corrige y el sync
     * no se marca para reintento por esto.
     */
    private suspend fun refreshDashboardCache() {
        dashboardRepository.refreshSummary()
        dashboardRepository.refreshTodos()
        dashboardRepository.refreshActivity(LocalDate.now(ZoneOffset.UTC).year)
    }

    private suspend fun pullSnapshot(
        syncSessionId: Long,
        cursor: String?,
        expectedGeneration: Long,
        epochs: OnlineEpochs,
    ): Boolean {
        val response = try {
            api.syncPull(SyncPullRequestDto(since = cursor))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            return isRetryable(error.toApiFailure())
        }
        if (!sessionActive(syncSessionId)) return false
        val propertyResult = propertyRepository.applyPull(
            response,
            syncSessionId,
            expectedGeneration,
            epochs.property,
        )
        if (!sessionActive(syncSessionId)) return false
        val leaseResult = leaseRepository.applyPull(
            response,
            syncSessionId,
            expectedGeneration,
            epochs.lease,
        )
        if (!sessionActive(syncSessionId)) return false
        val tenantResult = tenantRepository.applyPull(
            response,
            syncSessionId,
            expectedGeneration,
            epochs.tenant,
        )
        if (!sessionActive(syncSessionId)) return false
        val rentResult = rentRepository.applyPull(
            response,
            syncSessionId,
            expectedGeneration,
            epochs.rent,
        )
        if (!sessionActive(syncSessionId)) return false
        templateRepository.applyPull(response.templates, response.removedTemplateIds)
        documentRepository.applyPull(response.documents, response.removedDocumentIds)
        val failures = listOfNotNull(
            propertyResult.exceptionOrNull(),
            leaseResult.exceptionOrNull(),
            tenantResult.exceptionOrNull(),
            rentResult.exceptionOrNull(),
        )
        return failures.any { isRetryable(it.toApiFailure()) }
    }

    private data class OnlineEpochs(
        val property: Long,
        val lease: Long,
        val tenant: Long,
        val rent: Long,
    )

    private suspend fun pushPending(syncSessionId: Long): Boolean {
        val initialMaxId = opDao.maxId() ?: 0L
        var lastId = 0L
        while (true) {
            val op = opDao.nextOpAfter(lastId) ?: return false
            lastId = op.id
            if (op.id > initialMaxId && op.operation != SyncOperation.DELETE.wire) continue
            if (!sessionActive(syncSessionId)) return false
            val shouldRetry = when (SyncEntityType.fromWire(op.entityType)) {
                SyncEntityType.PROPERTY -> processProperty(op, syncSessionId)
                SyncEntityType.LEASE -> processLease(op, syncSessionId)
                SyncEntityType.TENANT -> processTenant(op, syncSessionId)
                SyncEntityType.RENT, null -> {
                    opDao.deleteById(op.id)
                    false
                }
            }
            if (shouldRetry) return true
        }
    }

    private suspend fun claimOp(op: PendingSyncOpEntity, syncSessionId: Long): Boolean {
        if (!sessionActive(syncSessionId)) return false
        val claimed = opDao.markDispatched(op.id, System.currentTimeMillis(), op.payloadJson)
        if (claimed == 0) return false
        return sessionActive(syncSessionId)
    }

    private suspend fun processProperty(op: PendingSyncOpEntity, syncSessionId: Long): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = propertyDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null &&
            !(operation == SyncOperation.CREATE && opDao.hasPendingDeleteForLocal(op.localId))
        ) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<PropertyWriteDto>(op.payloadJson)
                    if (!claimOp(op, syncSessionId)) return false
                    val response = api.createProperty(op.idempotencyKey, body)
                    if (sessionActive(syncSessionId)) persistPropertySuccess(op, response, syncSessionId)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markPropertyConflict(op, "Propiedad sin server_id para actualizar")
                        return false
                    }
                    val body = json.parseToJsonElement(op.payloadJson).jsonObject
                    if (!claimOp(op, syncSessionId)) return false
                    val response = api.updateProperty(serverId, body)
                    if (sessionActive(syncSessionId)) persistPropertySuccess(op, response, syncSessionId)
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<PropertyDto>(op.payloadJson)
                    val serverId = entity?.serverId ?: op.serverId ?: snapshot.id
                    if (!claimOp(op, syncSessionId)) return false
                    api.deleteProperty(serverId)
                    if (sessionActive(syncSessionId)) {
                        db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                    }
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handlePropertyFailure(op, operation, error, syncSessionId)
        }
    }

    private suspend fun persistPropertySuccess(
        op: PendingSyncOpEntity,
        response: PropertyDto,
        syncSessionId: Long,
    ) {
        db.withTransaction {
            if (!sessionActive(syncSessionId)) return@withTransaction
            opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
            val pending = opDao.latestForLocal(op.localId)
            val current = propertyDao.byLocalId(op.localId)
            when {
                pending != null && current != null -> {
                    val status = pendingStatus(pending, current.syncStatus)
                    propertyDao.upsert(
                        current.copy(
                            serverId = response.id,
                            syncStatus = status.wire,
                            createdAt = response.createdAt.ifBlank { current.createdAt },
                            updatedAt = response.updatedAt.ifBlank { current.updatedAt },
                        ),
                    )
                }
                pending != null -> {
                    if (SyncOperation.fromWire(pending.operation) == SyncOperation.DELETE) {
                        opDao.assignServerId(pending.id, response.id, json.encodeToString(response))
                    }
                }
                current != null -> {
                    propertyDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                }
                else -> opDao.insert(
                    PendingSyncOpEntity(
                        localId = op.localId,
                        entityType = SyncEntityType.PROPERTY.wire,
                        operation = SyncOperation.DELETE.wire,
                        payloadJson = json.encodeToString(response),
                        idempotencyKey = java.util.UUID.randomUUID().toString(),
                        retryCount = 0,
                        lastError = null,
                        createdAt = System.currentTimeMillis(),
                        serverId = response.id,
                    ),
                )
            }
        }
    }

    private suspend fun pendingStatus(pending: PendingSyncOpEntity, currentStatus: String): SyncStatus =
        when (SyncOperation.fromWire(pending.operation)) {
            SyncOperation.CREATE -> {
                opDao.updateOperation(pending.id, SyncOperation.UPDATE.wire)
                SyncStatus.PENDING_UPDATE
            }
            SyncOperation.UPDATE -> SyncStatus.PENDING_UPDATE
            else -> SyncStatus.fromWire(currentStatus)
        }

    private suspend fun handlePropertyFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        error: Throwable,
        syncSessionId: Long,
    ): Boolean {
        if (!sessionActive(syncSessionId)) return false
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                when {
                    operation == SyncOperation.DELETE -> restorePropertySnapshot(op)
                    operation == SyncOperation.CREATE &&
                        op.serverId == null &&
                        opDao.hasPendingDeleteForLocal(op.localId) -> opDao.deleteForLocal(op.localId)
                    opDao.hasPendingDeleteForLocal(op.localId) -> db.withTransaction {
                        opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
                    }
                    else -> markPropertyConflict(op, failure.message ?: "Conflicto")
                }
                false
            }
            else -> {
                opDao.updateFailureIfPayloadMatches(
                    id = op.id,
                    payloadJson = op.payloadJson,
                    retryCount = op.retryCount + 1,
                    lastError = failure.message,
                )
                true
            }
        }
    }

    private suspend fun markPropertyConflict(
        op: PendingSyncOpEntity,
        message: String,
    ) {
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(op.id, op.payloadJson, message)
            if (updated > 0) {
                val current = propertyDao.byLocalId(op.localId) ?: return@withTransaction
                propertyDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
            }
        }
    }

    private suspend fun restorePropertySnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<PropertyDto>(op.payloadJson) }.getOrNull()
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(
                op.id,
                op.payloadJson,
                "Conflicto al eliminar la propiedad",
            )
            if (updated > 0) {
                val current = propertyDao.byLocalId(op.localId)
                if (current != null) {
                    propertyDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
                } else if (snapshot != null) {
                    propertyDao.upsert(
                        snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT),
                    )
                }
            }
        }
    }

    private suspend fun processLease(op: PendingSyncOpEntity, syncSessionId: Long): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = leaseDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null &&
            !(operation == SyncOperation.CREATE && opDao.hasPendingDeleteForLocal(op.localId))
        ) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<LeaseWriteDto>(op.payloadJson)
                    if (!claimOp(op, syncSessionId)) return false
                    val response = api.createLease(op.idempotencyKey, body)
                    if (sessionActive(syncSessionId)) persistLeaseSuccess(op, response, syncSessionId)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markLeaseConflict(op, "Plantilla sin server_id para actualizar")
                        return false
                    }
                    val body = json.parseToJsonElement(op.payloadJson).jsonObject
                    if (!claimOp(op, syncSessionId)) return false
                    val response = api.updateLease(serverId, body)
                    if (sessionActive(syncSessionId)) persistLeaseSuccess(op, response, syncSessionId)
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<LeaseDto>(op.payloadJson)
                    val serverId = entity?.serverId ?: op.serverId ?: snapshot.id
                    if (!claimOp(op, syncSessionId)) return false
                    api.deleteLease(serverId)
                    if (sessionActive(syncSessionId)) {
                        db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                    }
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handleLeaseFailure(op, operation, error, syncSessionId)
        }
    }

    private suspend fun persistLeaseSuccess(
        op: PendingSyncOpEntity,
        response: LeaseDto,
        syncSessionId: Long,
    ) {
        db.withTransaction {
            if (!sessionActive(syncSessionId)) return@withTransaction
            opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
            val pending = opDao.latestForLocal(op.localId)
            val current = leaseDao.byLocalId(op.localId)
            when {
                pending != null && current != null -> {
                    val status = pendingStatus(pending, current.syncStatus)
                    leaseDao.upsert(
                        current.copy(
                            serverId = response.id,
                            syncStatus = status.wire,
                            createdAt = response.createdAt.ifBlank { current.createdAt },
                            updatedAt = response.updatedAt.ifBlank { current.updatedAt },
                        ),
                    )
                }
                pending != null -> {
                    if (SyncOperation.fromWire(pending.operation) == SyncOperation.DELETE) {
                        opDao.assignServerId(pending.id, response.id, json.encodeToString(response))
                    }
                }
                current != null -> {
                    leaseDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                }
                else -> opDao.insert(
                    PendingSyncOpEntity(
                        localId = op.localId,
                        entityType = SyncEntityType.LEASE.wire,
                        operation = SyncOperation.DELETE.wire,
                        payloadJson = json.encodeToString(response),
                        idempotencyKey = java.util.UUID.randomUUID().toString(),
                        retryCount = 0,
                        lastError = null,
                        createdAt = System.currentTimeMillis(),
                        serverId = response.id,
                    ),
                )
            }
        }
    }

    private suspend fun handleLeaseFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        error: Throwable,
        syncSessionId: Long,
    ): Boolean {
        if (!sessionActive(syncSessionId)) return false
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                when {
                    operation == SyncOperation.DELETE -> restoreLeaseSnapshot(op)
                    operation == SyncOperation.CREATE &&
                        op.serverId == null &&
                        opDao.hasPendingDeleteForLocal(op.localId) -> opDao.deleteForLocal(op.localId)
                    opDao.hasPendingDeleteForLocal(op.localId) -> db.withTransaction {
                        opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
                    }
                    else -> markLeaseConflict(op, failure.message ?: "Conflicto")
                }
                false
            }
            else -> {
                opDao.updateFailureIfPayloadMatches(
                    id = op.id,
                    payloadJson = op.payloadJson,
                    retryCount = op.retryCount + 1,
                    lastError = failure.message,
                )
                true
            }
        }
    }

    private suspend fun markLeaseConflict(
        op: PendingSyncOpEntity,
        message: String,
    ) {
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(op.id, op.payloadJson, message)
            if (updated > 0) {
                val current = leaseDao.byLocalId(op.localId) ?: return@withTransaction
                leaseDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
            }
        }
    }

    private suspend fun restoreLeaseSnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<LeaseDto>(op.payloadJson) }.getOrNull()
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(
                op.id,
                op.payloadJson,
                "Conflicto al eliminar la plantilla",
            )
            if (updated > 0) {
                val current = leaseDao.byLocalId(op.localId)
                if (current != null) {
                    leaseDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
                } else if (snapshot != null) {
                    leaseDao.upsert(
                        snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT),
                    )
                }
            }
        }
    }

    private suspend fun processTenant(op: PendingSyncOpEntity, syncSessionId: Long): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = tenantDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null &&
            !(operation == SyncOperation.CREATE && opDao.hasPendingDeleteForLocal(op.localId))
        ) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<TenantWriteDto>(op.payloadJson)
                    if (!claimOp(op, syncSessionId)) return false
                    val response = api.createTenant(op.idempotencyKey, body)
                    if (sessionActive(syncSessionId)) persistTenantSuccess(op, response, syncSessionId)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markTenantConflict(op, "Inquilino sin server_id para actualizar")
                        return false
                    }
                    val body = json.parseToJsonElement(op.payloadJson).jsonObject
                    if (!claimOp(op, syncSessionId)) return false
                    val tenantEpoch = db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                    val renewalEpoch = db.localMetaDao().current(LocalMetaKeys.TENANT_RENEWAL_EPOCH)
                    val changesEndDate = body.containsKey("end_date")
                    val response = api.updateTenant(serverId, body)
                    if (sessionActive(syncSessionId)) {
                        persistTenantSuccess(
                            op = op,
                            response = response,
                            syncSessionId = syncSessionId,
                            tenantEpoch = tenantEpoch,
                            renewalEpoch = renewalEpoch,
                            changesEndDate = changesEndDate,
                        )
                    }
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<TenantDto>(op.payloadJson)
                    val serverId = entity?.serverId ?: op.serverId ?: snapshot.id
                    if (!claimOp(op, syncSessionId)) return false
                    api.deleteTenant(serverId)
                    if (sessionActive(syncSessionId)) {
                        db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                    }
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handleTenantFailure(op, operation, error, syncSessionId)
        }
    }

    private suspend fun persistTenantSuccess(
        op: PendingSyncOpEntity,
        response: TenantDto,
        syncSessionId: Long,
        tenantEpoch: Long? = null,
        renewalEpoch: Long? = null,
        changesEndDate: Boolean = false,
    ) {
        db.withTransaction {
            if (!sessionActive(syncSessionId)) return@withTransaction
            opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
            val pending = opDao.latestForLocal(op.localId)
            val current = tenantDao.byLocalId(op.localId)
            val priorPropertyIds = if (current != null) {
                tenantDao.propertiesFor(op.localId).map { it.propertyId }
            } else {
                emptyList()
            }
            when {
                pending != null && current != null -> {
                    val status = pendingStatus(pending, current.syncStatus)
                    tenantDao.upsert(
                        current.copy(
                            serverId = response.id,
                            syncStatus = status.wire,
                            createdAt = response.createdAt.ifBlank { current.createdAt },
                            updatedAt = response.updatedAt.ifBlank { current.updatedAt },
                        ),
                    )
                    syncPropertyStatuses(propertyDao, tenantDao, priorPropertyIds)
                }
                pending != null -> {
                    if (SyncOperation.fromWire(pending.operation) == SyncOperation.DELETE) {
                        opDao.assignServerId(pending.id, response.id, json.encodeToString(response))
                    }
                }
                current != null -> {
                    val currentEpoch = db.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH)
                    val depositsChanged = tenantEpoch != null && currentEpoch != tenantEpoch
                    val currentRenewalEpoch =
                        db.localMetaDao().current(LocalMetaKeys.TENANT_RENEWAL_EPOCH)
                    val renewalChanged = renewalEpoch != null && currentRenewalEpoch != renewalEpoch
                    val synced = response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED)
                    val entity = synced.copy(
                        endDate = if (renewalChanged && !changesEndDate) {
                            current.endDate
                        } else {
                            synced.endDate
                        },
                        renewalCount = if (renewalChanged) current.renewalCount else synced.renewalCount,
                        lastRenewedAt = if (renewalChanged) current.lastRenewedAt else synced.lastRenewedAt,
                        depositBalance = if (depositsChanged) {
                            current.depositBalance
                        } else {
                            synced.depositBalance
                        },
                    )
                    replaceTenantGraph(
                        entity = entity,
                        contacts = response.toContactEntities(op.localId),
                        properties = response.toPropertyEntities(op.localId),
                        deposits = response.toDepositEntities(op.localId),
                        preserveDeposits = depositsChanged,
                    )
                    syncPropertyStatuses(
                        propertyDao,
                        tenantDao,
                        priorPropertyIds + response.properties.map { it.propertyId },
                    )
                }
                else -> opDao.insert(
                    PendingSyncOpEntity(
                        localId = op.localId,
                        entityType = SyncEntityType.TENANT.wire,
                        operation = SyncOperation.DELETE.wire,
                        payloadJson = json.encodeToString(response),
                        idempotencyKey = java.util.UUID.randomUUID().toString(),
                        retryCount = 0,
                        lastError = null,
                        createdAt = System.currentTimeMillis(),
                        serverId = response.id,
                    ),
                )
            }
        }
    }

    private suspend fun replaceTenantGraph(
        entity: com.deptos.android.data.local.TenantEntity,
        contacts: List<com.deptos.android.data.local.TenantContactEntity>,
        properties: List<com.deptos.android.data.local.TenantPropertyEntity>,
        deposits: List<com.deptos.android.data.local.SecurityDepositEntity>,
        preserveDeposits: Boolean = false,
    ) {
        tenantDao.upsert(entity)
        tenantDao.deleteContactsFor(entity.localId)
        tenantDao.insertContacts(contacts)
        tenantDao.deletePropertiesFor(entity.localId)
        tenantDao.insertProperties(properties)
        if (!preserveDeposits) {
            tenantDao.deleteDepositsFor(entity.localId)
            tenantDao.insertDeposits(deposits)
        }
    }

    private suspend fun handleTenantFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        error: Throwable,
        syncSessionId: Long,
    ): Boolean {
        if (!sessionActive(syncSessionId)) return false
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                db.withTransaction { opDao.deleteIfPayloadMatches(op.id, op.payloadJson) }
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                when {
                    operation == SyncOperation.DELETE -> restoreTenantSnapshot(op)
                    operation == SyncOperation.CREATE &&
                        op.serverId == null &&
                        opDao.hasPendingDeleteForLocal(op.localId) -> opDao.deleteForLocal(op.localId)
                    opDao.hasPendingDeleteForLocal(op.localId) -> db.withTransaction {
                        opDao.deleteIfPayloadMatches(op.id, op.payloadJson)
                    }
                    else -> markTenantConflict(op, failure.message ?: "Conflicto")
                }
                false
            }
            else -> {
                opDao.updateFailureIfPayloadMatches(
                    id = op.id,
                    payloadJson = op.payloadJson,
                    retryCount = op.retryCount + 1,
                    lastError = failure.message,
                )
                true
            }
        }
    }

    private suspend fun markTenantConflict(
        op: PendingSyncOpEntity,
        message: String,
    ) {
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(op.id, op.payloadJson, message)
            if (updated > 0) {
                val current = tenantDao.byLocalId(op.localId) ?: return@withTransaction
                tenantDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
            }
        }
    }

    private suspend fun restoreTenantSnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<TenantDto>(op.payloadJson) }.getOrNull()
        db.withTransaction {
            val updated = opDao.updateErrorIfPayloadMatches(
                op.id,
                op.payloadJson,
                "Conflicto al eliminar el inquilino",
            )
            if (updated > 0) {
                val current = tenantDao.byLocalId(op.localId)
                if (current != null) {
                    tenantDao.upsert(current.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
                } else if (snapshot != null) {
                    replaceTenantGraph(
                        entity = snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT),
                        contacts = snapshot.toContactEntities(op.localId),
                        properties = snapshot.toPropertyEntities(op.localId),
                        deposits = snapshot.toDepositEntities(op.localId),
                    )
                    syncPropertyStatuses(
                        propertyDao,
                        tenantDao,
                        snapshot.properties.map { it.propertyId },
                    )
                }
            }
        }
    }

    private fun sessionActive(originSessionId: Long): Boolean =
        sessionTokens.sessionId == originSessionId

    private fun isConflict(failure: ApiFailure): Boolean =
        failure is ApiFailure.Conflict || failure is ApiFailure.Validation

    private fun isRetryable(failure: ApiFailure): Boolean = when (failure) {
        is ApiFailure.Network -> true
        is ApiFailure.Unauthorized -> true
        is ApiFailure.LockedOut -> true
        is ApiFailure.Server -> failure.statusCode == 0 || failure.statusCode >= 500
        else -> false
    }
}
