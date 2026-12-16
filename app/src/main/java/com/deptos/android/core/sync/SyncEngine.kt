package com.deptos.android.core.sync

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.LeaseWriteDto
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.PropertyWriteDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.data.remote.dto.TenantWriteDto
import com.deptos.android.data.repository.toContactEntities
import com.deptos.android.data.repository.toDepositEntities
import com.deptos.android.data.repository.toEntity
import com.deptos.android.data.repository.toPropertyEntities
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.TenantRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

@Singleton
class SyncEngine @Inject constructor(
    private val api: DeptosApi,
    private val propertyDao: PropertyDao,
    private val leaseDao: LeaseDao,
    private val tenantDao: TenantDao,
    private val opDao: PendingSyncOpDao,
    private val propertyRepository: PropertyRepository,
    private val leaseRepository: LeaseRepository,
    private val tenantRepository: TenantRepository,
    private val json: Json,
) {
    private val syncMutex = Mutex()

    /** Devuelve `true` cuando WorkManager debe reintentar con backoff. */
    suspend fun sync(): Boolean = syncMutex.withLock {
        if (pushPending()) return@withLock true
        val propertyPull = propertyRepository.pullDelta()
        val leasePull = leaseRepository.pullDelta()
        val tenantPull = tenantRepository.pullDelta()
        val failures = listOfNotNull(
            propertyPull.exceptionOrNull(),
            leasePull.exceptionOrNull(),
            tenantPull.exceptionOrNull(),
        )
        failures.any { isRetryable(it.toApiFailure()) }
    }

    private suspend fun pushPending(): Boolean {
        for (op in opDao.allFifo()) {
            val shouldRetry = when (SyncEntityType.fromWire(op.entityType)) {
                SyncEntityType.PROPERTY -> processProperty(op)
                SyncEntityType.LEASE -> processLease(op)
                SyncEntityType.TENANT -> processTenant(op)
                null -> {
                    opDao.deleteById(op.id)
                    false
                }
            }
            if (shouldRetry) return true
        }
        return false
    }

    private suspend fun processProperty(op: PendingSyncOpEntity): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = propertyDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<PropertyWriteDto>(op.payloadJson)
                    val response = api.createProperty(op.idempotencyKey, body)
                    propertyDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                    opDao.deleteById(op.id)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markPropertyConflict(entity, op, "Propiedad sin server_id para actualizar")
                        return false
                    }
                    val body = json.decodeFromString<PropertyWriteDto>(op.payloadJson)
                    val response = api.updateProperty(serverId, body)
                    propertyDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                    opDao.deleteById(op.id)
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<PropertyDto>(op.payloadJson)
                    api.deleteProperty(snapshot.id)
                    opDao.deleteById(op.id)
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handlePropertyFailure(op, operation, entity, error)
        }
    }

    private suspend fun handlePropertyFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        entity: com.deptos.android.data.local.PropertyEntity?,
        error: Throwable,
    ): Boolean {
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                opDao.deleteById(op.id)
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                if (operation == SyncOperation.DELETE) restorePropertySnapshot(op)
                else markPropertyConflict(entity, op, failure.message ?: "Conflicto")
                false
            }
            else -> {
                opDao.update(op.copy(retryCount = op.retryCount + 1, lastError = failure.message))
                true
            }
        }
    }

    private suspend fun markPropertyConflict(
        entity: com.deptos.android.data.local.PropertyEntity?,
        op: PendingSyncOpEntity,
        message: String,
    ) {
        if (entity != null) {
            propertyDao.upsert(entity.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
        }
        opDao.update(op.copy(lastError = message))
    }

    private suspend fun restorePropertySnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<PropertyDto>(op.payloadJson) }.getOrNull()
        if (snapshot != null) {
            propertyDao.upsert(snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT))
        }
        opDao.update(op.copy(lastError = "Conflicto al eliminar la propiedad"))
    }

    private suspend fun processLease(op: PendingSyncOpEntity): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = leaseDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<LeaseWriteDto>(op.payloadJson)
                    val response = api.createLease(op.idempotencyKey, body)
                    leaseDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                    opDao.deleteById(op.id)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markLeaseConflict(entity, op, "Plantilla sin server_id para actualizar")
                        return false
                    }
                    val body = json.decodeFromString<LeaseWriteDto>(op.payloadJson)
                    val response = api.updateLease(serverId, body)
                    leaseDao.upsert(response.toEntity(localId = op.localId, syncStatus = SyncStatus.SYNCED))
                    opDao.deleteById(op.id)
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<LeaseDto>(op.payloadJson)
                    api.deleteLease(snapshot.id)
                    opDao.deleteById(op.id)
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handleLeaseFailure(op, operation, entity, error)
        }
    }

    private suspend fun handleLeaseFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        entity: com.deptos.android.data.local.LeaseEntity?,
        error: Throwable,
    ): Boolean {
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                opDao.deleteById(op.id)
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                if (operation == SyncOperation.DELETE) restoreLeaseSnapshot(op)
                else markLeaseConflict(entity, op, failure.message ?: "Conflicto")
                false
            }
            else -> {
                opDao.update(op.copy(retryCount = op.retryCount + 1, lastError = failure.message))
                true
            }
        }
    }

    private suspend fun markLeaseConflict(
        entity: com.deptos.android.data.local.LeaseEntity?,
        op: PendingSyncOpEntity,
        message: String,
    ) {
        if (entity != null) {
            leaseDao.upsert(entity.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
        }
        opDao.update(op.copy(lastError = message))
    }

    private suspend fun restoreLeaseSnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<LeaseDto>(op.payloadJson) }.getOrNull()
        if (snapshot != null) {
            leaseDao.upsert(snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT))
        }
        opDao.update(op.copy(lastError = "Conflicto al eliminar la plantilla"))
    }

    private suspend fun processTenant(op: PendingSyncOpEntity): Boolean {
        val operation = SyncOperation.fromWire(op.operation)
        if (operation == null) {
            opDao.deleteById(op.id)
            return false
        }
        val entity = tenantDao.byLocalId(op.localId)
        if (operation != SyncOperation.DELETE && entity == null) {
            opDao.deleteById(op.id)
            return false
        }
        if (entity?.syncStatus == SyncStatus.FAILED_CONFLICT.wire) return false

        return try {
            when (operation) {
                SyncOperation.CREATE -> {
                    val body = json.decodeFromString<TenantWriteDto>(op.payloadJson)
                    val response = api.createTenant(op.idempotencyKey, body)
                    storeServerTenant(response, op.localId)
                    opDao.deleteById(op.id)
                }
                SyncOperation.UPDATE -> {
                    val serverId = entity?.serverId
                    if (serverId == null) {
                        markTenantConflict(entity, op, "Inquilino sin server_id para actualizar")
                        return false
                    }
                    val body = json.decodeFromString<TenantWriteDto>(op.payloadJson)
                    val response = api.updateTenant(serverId, body)
                    storeServerTenant(response, op.localId)
                    opDao.deleteById(op.id)
                }
                SyncOperation.DELETE -> {
                    val snapshot = json.decodeFromString<TenantDto>(op.payloadJson)
                    api.deleteTenant(snapshot.id)
                    opDao.deleteById(op.id)
                }
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handleTenantFailure(op, operation, entity, error)
        }
    }

    private suspend fun storeServerTenant(response: TenantDto, localId: String) {
        tenantDao.replaceWithChildren(
            entity = response.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED),
            contacts = response.toContactEntities(localId),
            properties = response.toPropertyEntities(localId),
            deposits = response.toDepositEntities(localId),
        )
    }

    private suspend fun handleTenantFailure(
        op: PendingSyncOpEntity,
        operation: SyncOperation,
        entity: com.deptos.android.data.local.TenantEntity?,
        error: Throwable,
    ): Boolean {
        val failure = error.toApiFailure()
        return when {
            failure is ApiFailure.NotFound && operation == SyncOperation.DELETE -> {
                opDao.deleteById(op.id)
                false
            }
            isConflict(failure) || (!isRetryable(failure)) -> {
                if (operation == SyncOperation.DELETE) restoreTenantSnapshot(op)
                else markTenantConflict(entity, op, failure.message ?: "Conflicto")
                false
            }
            else -> {
                opDao.update(op.copy(retryCount = op.retryCount + 1, lastError = failure.message))
                true
            }
        }
    }

    private suspend fun markTenantConflict(
        entity: com.deptos.android.data.local.TenantEntity?,
        op: PendingSyncOpEntity,
        message: String,
    ) {
        if (entity != null) {
            tenantDao.upsert(entity.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire))
        }
        opDao.update(op.copy(lastError = message))
    }

    private suspend fun restoreTenantSnapshot(op: PendingSyncOpEntity) {
        val snapshot = runCatching { json.decodeFromString<TenantDto>(op.payloadJson) }.getOrNull()
        if (snapshot != null) {
            tenantDao.replaceWithChildren(
                entity = snapshot.toEntity(localId = op.localId, syncStatus = SyncStatus.FAILED_CONFLICT),
                contacts = snapshot.toContactEntities(op.localId),
                properties = snapshot.toPropertyEntities(op.localId),
                deposits = snapshot.toDepositEntities(op.localId),
            )
        }
        opDao.update(op.copy(lastError = "Conflicto al eliminar el inquilino"))
    }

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
