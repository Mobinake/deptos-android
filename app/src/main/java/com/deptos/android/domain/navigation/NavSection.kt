package com.deptos.android.domain.navigation

import androidx.annotation.StringRes
import com.deptos.android.R
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.UserAccount

enum class NavSection(
    @param:StringRes val labelRes: Int,
    val permissions: Set<String> = emptySet(),
    val isAdministration: Boolean = false,
) {
    PROPERTIES(R.string.nav_properties, setOf(Permissions.PROPERTY_VIEW)),
    LEASES(R.string.nav_leases, setOf(Permissions.LEASE_VIEW)),
    TENANTS(R.string.nav_tenants, setOf(Permissions.TENANT_VIEW)),
    RENTS(R.string.nav_rents, setOf(Permissions.RENT_VIEW)),
    DASHBOARD(R.string.nav_dashboard, setOf(Permissions.DASHBOARD_VIEW)),
    SEARCH(R.string.nav_search, setOf(Permissions.REALM_VIEW)),

    // why: el colaborador consulta la organización desde Ajustes; editar exige realm.manage, que
    // sólo tiene el dueño — #6
    ORGANIZATION(R.string.nav_organization, setOf(Permissions.REALM_MANAGE), isAdministration = true),
    ACCESS(R.string.nav_access, setOf(Permissions.REALM_MANAGE_MEMBERS), isAdministration = true),
    SETTINGS(R.string.nav_settings, isAdministration = true),
    ;

    fun isVisibleFor(user: UserAccount): Boolean =
        permissions.isEmpty() || permissions.any { user.hasPermission(it) }
}

fun visibleSections(user: UserAccount?): List<NavSection> {
    if (user == null) return emptyList()
    return NavSection.entries.filter { it.isVisibleFor(user) }
}

fun startSection(user: UserAccount): NavSection = when {
    NavSection.DASHBOARD.isVisibleFor(user) -> NavSection.DASHBOARD
    NavSection.RENTS.isVisibleFor(user) -> NavSection.RENTS
    else -> visibleSections(user).firstOrNull() ?: NavSection.PROPERTIES
}
