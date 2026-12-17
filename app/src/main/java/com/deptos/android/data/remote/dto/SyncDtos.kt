package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SyncPullRequestDto(
    val since: String? = null,
)

@Serializable
data class SyncPullResponseDto(
    @SerialName("server_time") val serverTime: String = "",
    val properties: List<PropertyDto> = emptyList(),
    val leases: List<LeaseDto> = emptyList(),
    val tenants: List<TenantDto> = emptyList(),
    val rents: List<RentSummaryDto> = emptyList(),
    val templates: List<TemplateDto> = emptyList(),
    val documents: List<DocumentDto> = emptyList(),
    @SerialName("removed_property_ids") val removedPropertyIds: List<Int> = emptyList(),
    @SerialName("removed_lease_ids") val removedLeaseIds: List<Int> = emptyList(),
    @SerialName("removed_tenant_ids") val removedTenantIds: List<Int> = emptyList(),
    @SerialName("removed_rent_ids") val removedRentIds: List<Int> = emptyList(),
    @SerialName("removed_template_ids") val removedTemplateIds: List<Int> = emptyList(),
    @SerialName("removed_document_ids") val removedDocumentIds: List<Int> = emptyList(),
)
