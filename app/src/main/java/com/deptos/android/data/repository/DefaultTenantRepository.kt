package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.SecurityDepositEntity
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncOperation
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.repository.TenantRepository
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

@Singleton
class DefaultTenantRepository @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val dao: TenantDao,
    private val opDao: PendingSyncOpDao,
    private val syncState: SyncStateStorage,
    private val syncTrigger: SyncTrigger,
    private val json: Json,
) : TenantRepository {
    override fun observeTenants(query: String, status: TenantStatus?): Flow<List<Tenant>> =
        dao.observeFiltered(query.trim(), status?.wire).map { rows -> rows.map { it.toDomainBasic() } }

    override fun observeTenant(localId: String): Flow<Tenant?> =
        dao.observeFull(localId).map { it?.toDomain() }

    override suspend fun create(draft: TenantDraft): Result<Tenant> = localCall {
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
            enqueue(
                localId = localId,
                operation = SyncOperation.CREATE,
                payloadJson = json.encodeToString(draft.toWriteDto()),
                idempotencyKey = UUID.randomUUID().toString(),
            )
            dao.fullByLocalId(localId)?.toDomain() ?: entity.toDomainBasic()
        }
        syncTrigger.requestSync()
        created
    }

    override suspend fun update(localId: String, draft: TenantDraft): Result<Tenant> = localCall {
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
            dao.replaceEditableChildren(
                entity = changed,
                contacts = draft.toContactEntities(localId),
                properties = draft.toPropertyEntities(localId),
            )
            val payload = json.encodeToString(draft.toWriteDto())
            val pending = opDao.latestForLocal(localId)
            if (pending != null && pending.operation != SyncOperation.DELETE.wire) {
                opDao.update(pending.copy(payloadJson = payload))
            } else {
                if (pending != null) opDao.deleteForLocal(localId)
                val operation = if (existing.tenant.serverId == null) SyncOperation.CREATE else SyncOperation.UPDATE
                enqueue(localId, operation, payload, UUID.randomUUID().toString())
            }
            dao.fullByLocalId(localId)?.toDomain() ?: changed.toDomainBasic()
        }
        syncTrigger.requestSync()
        updated
    }

    override suspend fun delete(localId: String): Result<Unit> = localCall {
        db.withTransaction {
            val existing = dao.fullByLocalId(localId) ?: failNotFound()
            opDao.deleteForLocal(localId)
            if (existing.tenant.serverId == null) {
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
            val existing = dao.fullByLocalId(localId) ?: failNotFound()
            val pending = opDao.latestForLocal(localId)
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
            } else {
                val status = if (existing.tenant.serverId == null) {
                    SyncStatus.PENDING_CREATE
                } else {
                    SyncStatus.PENDING_UPDATE
                }
                dao.upsert(existing.tenant.copy(syncStatus = status.wire))
                opDao.update(pending.copy(retryCount = 0, lastError = null))
            }
        }
        syncTrigger.requestSync()
    }

    override suspend fun addDeposit(
        tenantLocalId: String,
        draft: SecurityDepositDraft,
    ): Result<SecurityDeposit> = localCall {
        val existing = dao.byLocalId(tenantLocalId) ?: failNotFound()
        val serverId = existing.serverId
            ?: throw ApiFailure.Validation("El inquilino debe sincronizarse antes de registrar depósitos")
        val dto = try {
            api.addDeposit(serverId, draft.toCreateDto())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            throw mapOnlineFailure(error, "Se necesita conexión para registrar depósitos")
        }
        val deposit = dto.toEntity(tenantLocalId)
        db.withTransaction {
            dao.insertDeposit(deposit)
            val balance = computeBalance(dao.depositsFor(tenantLocalId))
            val current = dao.byLocalId(tenantLocalId) ?: existing
            dao.upsert(current.copy(depositBalance = balance, updatedAt = nowIso()))
        }
        dto.toDomain()
    }

    override suspend fun renew(tenantLocalId: String): Result<Tenant> = localCall {
        val existing = dao.fullByLocalId(tenantLocalId) ?: failNotFound()
        val serverId = existing.tenant.serverId
            ?: throw ApiFailure.Validation("El inquilino debe sincronizarse antes de renovar")
        val dto = try {
            api.renewTenant(serverId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            throw mapOnlineFailure(error, "Se necesita conexión para renovar")
        }
        db.withTransaction {
            dao.replaceWithChildren(
                entity = dto.toEntity(localId = tenantLocalId, syncStatus = SyncStatus.SYNCED),
                contacts = dto.toContactEntities(tenantLocalId),
                properties = dto.toPropertyEntities(tenantLocalId),
                deposits = dto.toDepositEntities(tenantLocalId),
            )
            opDao.deleteForLocal(tenantLocalId)
        }
        dao.fullByLocalId(tenantLocalId)?.toDomain()
            ?: dto.toEntity(localId = tenantLocalId, syncStatus = SyncStatus.SYNCED).toDomainBasic()
    }

    override suspend fun pullDelta(): Result<Unit> = localCall {
        val since = syncState.lastSyncAt(SyncEntityType.TENANT)
        var offset = 0
        var maxUpdated: String? = null
        while (true) {
            val page = api.tenants(limit = PAGE_LIMIT, offset = offset, updatedSince = since)
            page.items.forEach { dto ->
                maxUpdated = maxIso(maxUpdated, dto.updatedAt)
                upsertFromServer(dto)
            }
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total) break
        }
        maxUpdated?.let { syncState.setLastSyncAt(SyncEntityType.TENANT, it) }
    }

    private suspend fun upsertFromServer(dto: TenantDto) {
        db.withTransaction {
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
                }
                SyncStatus.fromWire(existing.syncStatus) == SyncStatus.SYNCED -> {
                    val localId = existing.localId
                    dao.replaceWithChildren(
                        entity = dto.toEntity(localId = localId, syncStatus = SyncStatus.SYNCED),
                        contacts = dto.toContactEntities(localId),
                        properties = dto.toPropertyEntities(localId),
                        deposits = dto.toDepositEntities(localId),
                    )
                }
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
                entityType = SyncEntityType.TENANT.wire,
                operation = operation.wire,
                payloadJson = payloadJson,
                idempotencyKey = idempotencyKey,
                retryCount = 0,
                lastError = null,
                createdAt = System.currentTimeMillis(),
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

    private companion object {
        const val PAGE_LIMIT = 200
    }
}
