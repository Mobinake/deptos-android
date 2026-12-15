package com.deptos.android.data.repository

import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.RealmDao
import com.deptos.android.data.local.RealmEntity
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.MemberCreateDto
import com.deptos.android.data.remote.dto.RealmDto
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.OrganizationPatch
import com.deptos.android.domain.repository.RealmRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.json.Json

@Singleton
class DefaultRealmRepository @Inject constructor(
    private val api: DeptosApi,
    private val realmDao: RealmDao,
    private val json: Json,
) : RealmRepository {
    override fun observe(): Flow<Organization?> = realmDao.observe().mapNotNull { it?.toDomain() }

    override suspend fun refresh(): Result<Organization> = apiCall { cache(api.realm()) }

    override suspend fun update(patch: OrganizationPatch): Result<Organization> =
        apiCall { cache(api.updateRealm(patch.toDto())) }

    override suspend fun members(): Result<List<OrganizationMember>> =
        apiCall { api.members().map { it.toDomain() } }

    override suspend fun addMember(member: NewMember): Result<OrganizationMember> = apiCall {
        api.addMember(
            MemberCreateDto(
                email = member.email.trim(),
                firstname = member.firstname.trim(),
                lastname = member.lastname.trim(),
                password = member.password,
            ),
        ).toDomain()
    }

    override suspend fun removeMember(userId: Int): Result<Unit> = apiCall {
        api.removeMember(userId)
    }

    private suspend fun cache(dto: RealmDto): Organization {
        realmDao.upsert(
            RealmEntity(
                id = dto.id,
                name = dto.name,
                currency = dto.currency,
                payloadJson = json.encodeToString(dto),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        return dto.toDomain()
    }

    private fun RealmEntity.toDomain(): Organization? = runCatching {
        json.decodeFromString<RealmDto>(payloadJson).toDomain()
    }.getOrNull()

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }
}
