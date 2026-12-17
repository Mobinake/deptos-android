package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DashboardPeriodDto(
    val year: Int,
    val month: Int,
)

@Serializable
data class DashboardPropertiesDto(
    val total: Int,
    val occupied: Int,
    val vacant: Int,
    @SerialName("occupancy_rate") val occupancyRate: String,
)

@Serializable
data class DashboardMonthDto(
    val expected: String,
    val collected: String,
    val pending: String,
)

@Serializable
data class TopDebtorDto(
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    @SerialName("total_debt") val totalDebt: String,
    @SerialName("months_owed") val monthsOwed: Int,
    @SerialName("property_names") val propertyNames: List<String> = emptyList(),
)

@Serializable
data class DashboardSummaryDto(
    val period: DashboardPeriodDto,
    val properties: DashboardPropertiesDto,
    val month: DashboardMonthDto,
    @SerialName("near_renewal") val nearRenewal: List<ContractNearRenewalDto> = emptyList(),
    @SerialName("top_debtors") val topDebtors: List<TopDebtorDto> = emptyList(),
)

@Serializable
data class TodoDto(
    val key: String,
    val label: String,
    val completed: Boolean,
    val blocked: Boolean = false,
    val optional: Boolean = false,
)

@Serializable
data class TodoListDto(
    val items: List<TodoDto> = emptyList(),
)

@Serializable
data class ActivityMonthDto(
    val month: Int,
    val total: String,
    val paid: String,
    val balance: String,
)

@Serializable
data class ActivityTenantDto(
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    val reference: String? = null,
    val months: List<ActivityMonthDto> = emptyList(),
)

@Serializable
data class DashboardActivityDto(
    val year: Int,
    val tenants: List<ActivityTenantDto> = emptyList(),
)
