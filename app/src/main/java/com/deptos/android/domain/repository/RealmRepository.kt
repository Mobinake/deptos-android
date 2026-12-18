package com.deptos.android.domain.repository

import com.deptos.android.domain.model.MemberUpdate
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.OrganizationPatch
import kotlinx.coroutines.flow.Flow

interface RealmRepository {
    fun observe(): Flow<Organization?>

    suspend fun refresh(): Result<Organization>

    suspend fun update(patch: OrganizationPatch): Result<Organization>

    suspend fun members(includeInactive: Boolean = false): Result<List<OrganizationMember>>

    suspend fun addMember(member: NewMember): Result<OrganizationMember>

    suspend fun removeMember(userId: Int): Result<Unit>

    suspend fun updateMember(userId: Int, update: MemberUpdate): Result<OrganizationMember>

    suspend fun activateMember(userId: Int): Result<OrganizationMember>

    suspend fun deactivateMember(userId: Int): Result<OrganizationMember>

    suspend fun resetMemberPassword(userId: Int, newPass: String): Result<Unit>
}
