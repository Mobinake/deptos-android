package com.deptos.android.domain.model

enum class RealmRole(val wire: String) {
    OWNER("owner"),
    COLLABORATOR("collaborator"),
    ;

    companion object {
        fun fromWire(value: String?): RealmRole? = entries.firstOrNull { it.wire == value }
    }
}

data class UserAccount(
    val id: Int,
    val email: String,
    val firstname: String = "",
    val lastname: String = "",
    val realmId: Int = 0,
    val role: RealmRole,
    val permissions: Set<String> = emptySet(),
) {
    val fullName: String
        get() = listOf(firstname.trim(), lastname.trim()).filter { it.isNotBlank() }.joinToString(" ")

    val isOwner: Boolean
        get() = role == RealmRole.OWNER

    fun hasPermission(permission: String?): Boolean {
        if (permission == null) return true
        if (isOwner) return true
        return permission in permissions
    }
}

object Permissions {
    const val REALM_VIEW = "realm.view"
    const val REALM_MANAGE = "realm.manage"
    const val REALM_MANAGE_MEMBERS = "realm.manage_members"
    const val PROPERTY_VIEW = "property.view"
    const val PROPERTY_WRITE = "property.write"
    const val LEASE_VIEW = "lease.view"
    const val LEASE_WRITE = "lease.write"
    const val TENANT_VIEW = "tenant.view"
    const val TENANT_WRITE = "tenant.write"
    const val RENT_VIEW = "rent.view"
    const val RENT_WRITE = "rent.write"
    const val DASHBOARD_VIEW = "dashboard.view"
    const val DOCUMENT_VIEW = "document.view"
    const val DOCUMENT_WRITE = "document.write"
}
