package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.local.RentDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.RentPaymentsCreateDto
import com.deptos.android.data.remote.dto.SyncPullRequestDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.repository.RentRepository
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class DefaultRentRepository @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val dao: RentDao,
    private val syncState: SyncStateStorage,
    private val networkMonitor: NetworkMonitor,
    private val sessionTokens: SessionTokens = SessionTokens(),
) : RentRepository {
    private val mutationMutex = Mutex()
    private val onlineMutex = Mutex()

    override fun observeMonthlyRents(
        year: Int,
        month: Int,
        status: RentStatus?,
    ): Flow<List<RentSummary>> =
        dao.observeMonth(year, month, status?.wire).map { rows -> rows.map { it.toDomain() } }

    override fun observeTenantRents(tenantId: Int): Flow<List<RentSummary>> =
        dao.observeTenantRents(tenantId).map { rows -> rows.map { it.toDomain() } }

    override fun observeRentDetail(tenantId: Int, term: Long): Flow<RentDetail?> =
        dao.observeDetail(tenantId, term).map { it?.toDomain() }

    override suspend fun refreshMonthlyRents(
        year: Int,
        month: Int,
        status: RentStatus?,
    ): Result<RentMonthTotals> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        ensureSession(sessionId, generation)
        val response = api.monthlyRents(year = year, month = month, status = status?.wire)
        mutationMutex.withLock {
            db.withTransaction {
                ensureSession(sessionId, generation)
                val keepIds = response.items.map { it.id }
                val existingById = if (keepIds.isEmpty()) {
                    emptyMap()
                } else {
                    dao.byIds(keepIds).associateBy { it.id }
                }
                if (response.items.isNotEmpty()) {
                    dao.upsertRents(response.items.map { it.toEntity(existingById[it.id]) })
                }
                if (keepIds.isEmpty()) {
                    dao.deleteMonth(year = year, month = month, status = status?.wire)
                } else {
                    dao.deleteMonthExcept(
                        year = year,
                        month = month,
                        status = status?.wire,
                        keepIds = keepIds,
                    )
                }
            }
        }
        response.totals.toDomain()
    }

    override suspend fun refreshTenantRents(tenantId: Int): Result<List<RentSummary>> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        ensureSession(sessionId, generation)
        val response = api.tenantRents(tenantId)
        mutationMutex.withLock {
            db.withTransaction {
                ensureSession(sessionId, generation)
                val keepIds = response.items.map { it.id }
                val existingById = if (keepIds.isEmpty()) {
                    emptyMap()
                } else {
                    dao.byIds(keepIds).associateBy { it.id }
                }
                if (response.items.isNotEmpty()) {
                    dao.upsertRents(response.items.map { it.toEntity(existingById[it.id]) })
                }
                if (keepIds.isEmpty()) {
                    dao.deleteForTenant(tenantId)
                } else {
                    dao.deleteForTenantExcept(tenantId, keepIds)
                }
            }
        }
        response.items.map { it.toDomain() }
    }

    override suspend fun refreshRentDetail(tenantId: Int, term: Long): Result<RentDetail> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        ensureSession(sessionId, generation)
        val dto = api.rentDetail(tenantId, term)
        mutationMutex.withLock {
            db.withTransaction {
                ensureSession(sessionId, generation)
                dao.replaceDetail(
                    rent = dto.toEntity(),
                    lineItems = dto.toLineItemEntities(),
                    payments = dto.toPaymentEntities(),
                )
            }
        }
        dto.toDomain()
    }

    override suspend fun recordPayment(
        tenantId: Int,
        term: Long,
        draft: RentPaymentDraft,
        idempotencyKey: String?,
    ): Result<RentDetail> = onlineMutex.withLock {
        apiCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            ensureSession(sessionId, generation)

            if (!networkMonitor.currentOnline()) {
                throw ApiFailure.Validation(OFFLINE_PAYMENT_MESSAGE, OFFLINE_PAYMENT_CODE)
            }

            val parsedAmount = draft.amount.trim().toBigDecimalOrNull()
            val validDate = DATE_REGEX.matches(draft.date.trim()) &&
                runCatching { LocalDate.parse(draft.date.trim()) }.isSuccess
            if (parsedAmount == null || parsedAmount <= BigDecimal.ZERO || !validDate) {
                throw ApiFailure.Validation("Importe o fecha del pago inválidos.")
            }

            val key = idempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val body = RentPaymentsCreateDto(payments = listOf(draft.toPaymentInDto()))

            val dto = try {
                api.recordRentPayment(
                    tenantId = tenantId,
                    term = term,
                    idempotencyKey = key,
                    body = body,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val mapped = error.toApiFailure()
                if (mapped is ApiFailure.Network) {
                    throw ApiFailure.Validation(OFFLINE_PAYMENT_MESSAGE, OFFLINE_PAYMENT_CODE)
                }
                throw mapped
            }

            mutationMutex.withLock {
                val applied = db.withTransaction {
                    if (!sessionActive(sessionId, generation)) return@withTransaction false
                    dao.replaceDetail(
                        rent = dto.toEntity(),
                        lineItems = dto.toLineItemEntities(),
                        payments = dto.toPaymentEntities(),
                    )
                    db.localMetaDao().bump(LocalMetaKeys.RENT_ONLINE_EPOCH)
                    true
                }
                if (!applied) throw ApiFailure.Unauthorized("Sesión inválida")
            }

            dto.toDomain()
        }
    }

    override suspend fun adjustRent(
        tenantId: Int,
        term: Long,
        draft: RentAdjustmentsDraft,
        idempotencyKey: String?,
    ): Result<RentDetail> = onlineMutex.withLock {
        apiCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            ensureSession(sessionId, generation)

            if (!networkMonitor.currentOnline()) {
                throw ApiFailure.Validation(OFFLINE_ADJUSTMENT_MESSAGE, OFFLINE_ADJUSTMENT_CODE)
            }

            if (draft.debts == null && draft.discounts == null) {
                throw ApiFailure.Validation("Indicá al menos un ajuste para actualizar.")
            }
            val allItems = draft.debts.orEmpty() + draft.discounts.orEmpty()
            if (draft.debts.orEmpty().size > MAX_ADJUSTMENTS_PER_KIND ||
                draft.discounts.orEmpty().size > MAX_ADJUSTMENTS_PER_KIND
            ) {
                throw ApiFailure.Validation("Máximo $MAX_ADJUSTMENTS_PER_KIND ajustes por tipo.")
            }
            val validItems = allItems.all { item ->
                val desc = item.description.trim()
                val amount = item.amount.trim().toBigDecimalOrNull()
                desc.isNotEmpty() &&
                    desc.length <= MAX_ADJUSTMENT_DESC_LENGTH &&
                    amount != null &&
                    amount > BigDecimal.ZERO
            }
            if (!validItems) {
                throw ApiFailure.Validation("Descripción o importe de ajuste inválidos.")
            }

            val key = idempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val body = draft.toRequest()

            val dto = try {
                api.adjustRent(
                    tenantId = tenantId,
                    term = term,
                    idempotencyKey = key,
                    body = body,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val mapped = error.toApiFailure()
                if (mapped is ApiFailure.Network) {
                    throw ApiFailure.Validation(OFFLINE_ADJUSTMENT_MESSAGE, OFFLINE_ADJUSTMENT_CODE)
                }
                throw mapped
            }

            mutationMutex.withLock {
                val applied = db.withTransaction {
                    if (!sessionActive(sessionId, generation)) return@withTransaction false
                    dao.replaceDetail(
                        rent = dto.toEntity(),
                        lineItems = dto.toLineItemEntities(),
                        payments = dto.toPaymentEntities(),
                    )
                    db.localMetaDao().bump(LocalMetaKeys.RENT_ONLINE_EPOCH)
                    true
                }
                if (!applied) throw ApiFailure.Unauthorized("Sesión inválida")
            }

            dto.toDomain()
        }
    }

    override suspend fun pullDelta(): Result<Unit> = onlineMutex.withLock {
        apiCall {
            val sessionId = sessionTokens.sessionId
            val generation = syncState.generation()
            val epoch = db.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH)
            val since = syncState.lastSyncAt(SyncEntityType.RENT)
            ensureSession(sessionId, generation)
            val response = api.syncPull(SyncPullRequestDto(since = since))
            ensureSession(sessionId, generation)
            ensureOnlineEpoch(epoch)
            applyRentPull(response, sessionId, generation, epoch)
        }
    }

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = onlineMutex.withLock {
        apiCall {
            val generation = expectedGeneration ?: syncState.generation()
            val epoch = expectedOnlineEpoch ?: db.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH)
            ensureSession(sessionId, generation)
            ensureOnlineEpoch(epoch)
            applyRentPull(response, sessionId, generation, epoch)
        }
    }

    private suspend fun applyRentPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        generation: Long,
        onlineEpoch: Long,
    ) {
        if (response.rents.isNotEmpty() || response.removedRentIds.isNotEmpty()) {
            mutationMutex.withLock {
                db.withTransaction {
                    ensureSession(sessionId, generation)
                    ensureOnlineEpoch(onlineEpoch)
                    if (response.rents.isNotEmpty()) {
                        val existingById = dao.byIds(response.rents.map { it.id }).associateBy { it.id }
                        dao.upsertRents(response.rents.map { it.toEntity(existingById[it.id]) })
                    }
                    if (response.removedRentIds.isNotEmpty()) {
                        dao.deleteByIds(response.removedRentIds)
                    }
                }
            }
        }
        ensureSession(sessionId, generation)
        ensureOnlineEpoch(onlineEpoch)
        if (response.serverTime.isNotBlank()) {
            syncState.setLastSyncAt(SyncEntityType.RENT, response.serverTime, generation)
        }
    }

    private suspend fun sessionActive(sessionId: Long, generation: Long): Boolean =
        sessionTokens.sessionId == sessionId && syncState.generation() == generation

    private suspend fun ensureSession(sessionId: Long, generation: Long) {
        if (!sessionActive(sessionId, generation)) {
            throw ApiFailure.Unauthorized("Sesión inválida")
        }
    }

    private suspend fun ensureOnlineEpoch(expected: Long) {
        if (db.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH) != expected) {
            throw ApiFailure.Network(IOException("Cambio online concurrente durante el pull"))
        }
    }

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    companion object {
        const val OFFLINE_PAYMENT_CODE = "OFFLINE_PAYMENT_BLOCKED"
        const val OFFLINE_PAYMENT_MESSAGE =
            "Sin conexión a internet. Conéctate para registrar pagos."
        const val OFFLINE_ADJUSTMENT_CODE = "OFFLINE_ADJUSTMENT_BLOCKED"
        const val OFFLINE_ADJUSTMENT_MESSAGE =
            "Sin conexión a internet. Conéctate para editar ajustes del período."
        private const val MAX_ADJUSTMENTS_PER_KIND = 50
        private const val MAX_ADJUSTMENT_DESC_LENGTH = 255
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}
