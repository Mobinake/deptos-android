package com.deptos.android.feature.tenants

import com.deptos.android.domain.model.TenantStatus

data class TenantDetailActionAvailability(
    val canEdit: Boolean,
    val canRenew: Boolean,
    val canAddMovement: Boolean,
    val canTerminate: Boolean,
    val canDelete: Boolean,
)

fun tenantDetailActions(
    canWrite: Boolean,
    status: TenantStatus,
    online: Boolean,
    hasServerId: Boolean,
    busy: Boolean,
): TenantDetailActionAvailability {
    val editable = canWrite && !busy
    val terminated = status == TenantStatus.TERMINATED
    return TenantDetailActionAvailability(
        canEdit = editable && !terminated,
        canRenew = editable && !terminated,
        canAddMovement = editable && !terminated,
        canTerminate = editable && status == TenantStatus.ACTIVE && online && hasServerId,
        canDelete = editable,
    )
}
