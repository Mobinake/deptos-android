package com.deptos.android.feature.shell

import kotlinx.serialization.Serializable

@Serializable
data object LoginRoute

@Serializable
data object SignupRoute

@Serializable
data class PropertiesRoute(
    val openLocalId: String? = null,
    val openServerId: Int? = null,
)

@Serializable
data class LeasesRoute(
    val openLocalId: String? = null,
    val openServerId: Int? = null,
)

@Serializable
data class TenantsRoute(
    val openLocalId: String? = null,
    val openServerId: Int? = null,
)

@Serializable
data class RentsRoute(
    val tenantId: Int? = null,
    val term: Long? = null,
)

@Serializable
data object DashboardRoute

@Serializable
data object ActivityRoute

@Serializable
data object SearchRoute

@Serializable
data object OrganizationRoute

@Serializable
data object AccessRoute

@Serializable
data object SettingsRoute

@Serializable
data object HelpRoute

@Serializable
data class DocumentsRoute(
    val tenantServerId: Int? = null,
    val tenantName: String? = null,
)

@Serializable
data object TemplatesRoute

@Serializable
data class EmailsRoute(
    val tenantId: Int? = null,
    val tenantName: String? = null,
)

@Serializable
data object RemindersRoute

@Serializable
data object PaymentMethodsRoute

@Serializable
data object InvoiceSeriesRoute
