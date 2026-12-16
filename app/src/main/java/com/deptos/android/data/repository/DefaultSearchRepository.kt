package com.deptos.android.data.repository

import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.domain.repository.SearchRepository
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

@Singleton
class DefaultSearchRepository @Inject constructor(
    private val api: DeptosApi,
    private val propertyDao: PropertyDao,
    private val leaseDao: LeaseDao,
    private val tenantDao: TenantDao,
) : SearchRepository {
    override fun observeLocalResults(query: String): Flow<SearchResults> {
        val term = query.trim()
        if (term.isEmpty()) return flowOf(SearchResults())
        return combine(
            propertyDao.search(term, LOCAL_LIMIT),
            leaseDao.search(term, LOCAL_LIMIT),
            tenantDao.search(term, LOCAL_LIMIT),
        ) { properties, leases, tenants ->
            SearchResults(
                properties = properties.map { it.toDomain() },
                leases = leases.map { it.toDomain() },
                tenants = tenants.map { it.toDomainBasic() },
            )
        }
    }

    override suspend fun searchRemote(query: String): Result<SearchResults> {
        val term = query.trim()
        if (term.isEmpty()) return Result.success(SearchResults())
        return try {
            Result.success(api.search(q = term, limit = REMOTE_LIMIT).toDomain())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error.toApiFailure())
        }
    }

    override fun observeNearRenewal(days: Int): Flow<List<ContractNearRenewal>> {
        val today = LocalDate.now(ZoneOffset.UTC)
        val limitDate = today.plusDays(days.coerceAtLeast(0).toLong())
        return combine(
            tenantDao.observeNearRenewal(today.toString(), limitDate.toString()),
            propertyDao.observeAll(),
        ) { tenants, properties ->
            val propertyNames = properties.mapNotNull { entity ->
                entity.serverId?.let { it to entity.name }
            }.toMap()
            tenants.map { row ->
                val tenant = row.tenant
                val endDate = runCatching { LocalDate.parse(tenant.endDate) }.getOrNull()
                ContractNearRenewal(
                    tenantServerId = tenant.serverId,
                    tenantLocalId = tenant.localId,
                    tenantName = tenant.name,
                    reference = tenant.reference,
                    endDate = tenant.endDate,
                    daysRemaining = endDate
                        ?.let { ChronoUnit.DAYS.between(today, it).toInt() }
                        ?: 0,
                    propertyNames = row.properties.map { assigned ->
                        propertyNames[assigned.propertyId] ?: "#${assigned.propertyId}"
                    },
                )
            }
        }
    }

    override suspend fun refreshNearRenewal(days: Int): Result<List<ContractNearRenewal>> = try {
        val fresh = api.contractsNearRenewal(days).map { dto ->
            val local = tenantDao.byServerId(dto.tenantId)
            ContractNearRenewal(
                tenantServerId = dto.tenantId,
                tenantLocalId = local?.localId,
                tenantName = dto.tenantName,
                reference = dto.reference,
                endDate = dto.endDate,
                daysRemaining = dto.daysRemaining,
                propertyNames = dto.propertyNames,
            )
        }
        Result.success(fresh)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private companion object {
        const val LOCAL_LIMIT = 20
        const val REMOTE_LIMIT = 10
    }
}
