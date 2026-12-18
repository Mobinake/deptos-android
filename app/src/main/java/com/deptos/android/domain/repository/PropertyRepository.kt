package com.deptos.android.domain.repository

import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import kotlinx.coroutines.flow.Flow

interface PropertyRepository {
    fun observeProperties(query: String = "", kind: PropertyKind? = null): Flow<List<Property>>

    fun observeProperty(localId: String): Flow<Property?>

    suspend fun create(draft: PropertyDraft): Result<Property>

    suspend fun update(localId: String, draft: PropertyDraft): Result<Property>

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

    suspend fun duplicateWarning(localId: String?, draft: PropertyDraft): DuplicateWarning?
}
