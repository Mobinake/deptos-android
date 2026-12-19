package com.deptos.android.domain.repository

import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseDraft
import kotlinx.coroutines.flow.Flow

interface LeaseRepository {
    fun observeLeases(activeOnly: Boolean? = null): Flow<List<Lease>>

    fun observeLease(localId: String): Flow<Lease?>

    suspend fun create(draft: LeaseDraft): Result<Lease>

    suspend fun update(localId: String, draft: LeaseDraft): Result<Lease>

    suspend fun delete(localId: String): Result<Unit>

    suspend fun retryConflict(localId: String): Result<Unit>

    suspend fun discardLocalChange(localId: String): Result<Unit>

    suspend fun pullDelta(): Result<Unit>

    suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long? = null,
        expectedOnlineEpoch: Long? = null,
    ): Result<Unit>

    suspend fun findLocalIdByServerId(serverId: Int): String?

    suspend fun deleteCheck(serverId: Int): Result<DeleteCheck>

    suspend fun duplicateWarning(localId: String?, draft: LeaseDraft): DuplicateWarning?
}
