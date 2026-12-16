package com.deptos.android.domain.model

data class SearchResults(
    val properties: List<Property> = emptyList(),
    val leases: List<Lease> = emptyList(),
    val tenants: List<Tenant> = emptyList(),
) {
    val isEmpty: Boolean
        get() = properties.isEmpty() && leases.isEmpty() && tenants.isEmpty()
}

data class ContractNearRenewal(
    val tenantServerId: Int? = null,
    val tenantLocalId: String? = null,
    val tenantName: String,
    val reference: String? = null,
    val endDate: String,
    val daysRemaining: Int,
    val propertyNames: List<String> = emptyList(),
)
