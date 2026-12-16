package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SearchResultDto(
    val q: String = "",
    val properties: List<PropertyDto> = emptyList(),
    val leases: List<LeaseDto> = emptyList(),
    val tenants: List<TenantDto> = emptyList(),
)

@Serializable
data class ContractNearRenewalDto(
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    val reference: String? = null,
    @SerialName("end_date") val endDate: String,
    @SerialName("days_remaining") val daysRemaining: Int,
    @SerialName("property_ids") val propertyIds: List<Int> = emptyList(),
    @SerialName("property_names") val propertyNames: List<String> = emptyList(),
)
