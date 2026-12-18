package com.deptos.android.domain.repository

import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.domain.model.TenantTerminationResult
import kotlinx.coroutines.flow.Flow

interface TenantRepository {
    fun observeTenants(query: String = "", status: TenantStatus? = null): Flow<List<Tenant>>

    fun observeTenant(localId: String): Flow<Tenant?>

    suspend fun create(draft: TenantDraft): Result<Tenant>

    suspend fun update(localId: String, draft: TenantDraft): Result<Tenant>

    suspend fun delete(localId: String): Result<Unit>

    suspend fun retryConflict(localId: String): Result<Unit>

    suspend fun discardLocalChange(localId: String): Result<Unit>

    suspend fun addDeposit(
        tenantLocalId: String,
        draft: SecurityDepositDraft,
        idempotencyKey: String? = null,
    ): Result<SecurityDeposit>

    suspend fun renew(tenantLocalId: String): Result<Tenant>

    suspend fun terminate(
        tenantLocalId: String,
        draft: TenantTerminationDraft,
        idempotencyKey: String? = null,
    ): Result<TenantTerminationResult>

    suspend fun pullDelta(): Result<Unit>

    suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long? = null,
        expectedOnlineEpoch: Long? = null,
    ): Result<Unit>

    suspend fun findLocalIdByServerId(serverId: Int): String?

    suspend fun deleteCheck(serverId: Int): Result<DeleteCheck>

    suspend fun duplicateWarning(localId: String?, draft: TenantDraft): DuplicateWarning?
}
