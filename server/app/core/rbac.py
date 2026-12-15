from enum import StrEnum

from app.models.user import RealmRole


class Permission(StrEnum):
    REALM_VIEW = "realm.view"
    REALM_MANAGE = "realm.manage"
    REALM_MANAGE_MEMBERS = "realm.manage_members"
    PROPERTY_VIEW = "property.view"
    PROPERTY_WRITE = "property.write"
    LEASE_VIEW = "lease.view"
    LEASE_WRITE = "lease.write"
    TENANT_VIEW = "tenant.view"
    TENANT_WRITE = "tenant.write"
    RENT_VIEW = "rent.view"
    RENT_WRITE = "rent.write"
    DASHBOARD_VIEW = "dashboard.view"
    ACCOUNTING_VIEW = "accounting.view"
    DOCUMENT_VIEW = "document.view"
    DOCUMENT_WRITE = "document.write"


_OWNER_ONLY_PERMISSIONS = frozenset({Permission.REALM_MANAGE, Permission.REALM_MANAGE_MEMBERS})

OWNER_PERMISSIONS: tuple[Permission, ...] = tuple(Permission)
COLLABORATOR_PERMISSIONS: tuple[Permission, ...] = tuple(
    permission for permission in Permission if permission not in _OWNER_ONLY_PERMISSIONS
)


_ROLE_PERMISSIONS: dict[RealmRole, tuple[Permission, ...]] = {
    RealmRole.OWNER: OWNER_PERMISSIONS,
    RealmRole.COLLABORATOR: COLLABORATOR_PERMISSIONS,
}


def permissions_for_role(role: RealmRole) -> list[str]:
    permissions = _ROLE_PERMISSIONS.get(role, ())
    return [permission.value for permission in permissions]


def role_has_permission(role: RealmRole, permission: str) -> bool:
    return permission in permissions_for_role(role)
