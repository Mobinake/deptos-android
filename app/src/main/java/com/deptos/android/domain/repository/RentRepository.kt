package com.deptos.android.domain.repository

import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import kotlinx.coroutines.flow.Flow

interface RentRepository {
    fun observeMonthlyRents(year: Int, month: Int, status: RentStatus? = null): Flow<List<RentSummary>>

    fun observeTenantRents(tenantId: Int): Flow<List<RentSummary>>

    fun observeRentDetail(tenantId: Int, term: Long): Flow<RentDetail?>

    suspend fun refreshMonthlyRents(
        year: Int,
        month: Int,
        status: RentStatus? = null,
    ): Result<RentMonthTotals>

    suspend fun refreshTenantRents(tenantId: Int): Result<List<RentSummary>>

    suspend fun refreshRentDetail(tenantId: Int, term: Long): Result<RentDetail>

    suspend fun recordPayment(
        tenantId: Int,
        term: Long,
        draft: RentPaymentDraft,
        idempotencyKey: String? = null,
    ): Result<RentDetail>

    suspend fun adjustRent(
        tenantId: Int,
        term: Long,
        draft: RentAdjustmentsDraft,
        idempotencyKey: String? = null,
    ): Result<RentDetail>

    suspend fun pullDelta(): Result<Unit>

    suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long? = null,
        expectedOnlineEpoch: Long? = null,
    ): Result<Unit>
}
