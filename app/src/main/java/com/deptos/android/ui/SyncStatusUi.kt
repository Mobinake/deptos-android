package com.deptos.android.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.ui.theme.DeptosExtendedTheme

enum class SyncStatusIcon {
    PENDING,
    CONFLICT,
}

data class SyncStatusInfo(
    @StringRes val labelRes: Int,
    @StringRes val explanationRes: Int,
    val icon: SyncStatusIcon,
    val isConflict: Boolean,
)

fun syncStatusInfo(status: SyncStatus): SyncStatusInfo? = when (status) {
    SyncStatus.SYNCED -> null
    SyncStatus.PENDING_CREATE -> SyncStatusInfo(
        labelRes = R.string.sync_pending_create,
        explanationRes = R.string.sync_pending_create_explanation,
        icon = SyncStatusIcon.PENDING,
        isConflict = false,
    )
    SyncStatus.PENDING_UPDATE -> SyncStatusInfo(
        labelRes = R.string.sync_pending_update,
        explanationRes = R.string.sync_pending_update_explanation,
        icon = SyncStatusIcon.PENDING,
        isConflict = false,
    )
    SyncStatus.FAILED_CONFLICT -> SyncStatusInfo(
        labelRes = R.string.sync_failed_conflict,
        explanationRes = R.string.sync_failed_conflict_explanation,
        icon = SyncStatusIcon.CONFLICT,
        isConflict = true,
    )
}

@Composable
fun syncStatusLabel(status: SyncStatus): String? =
    syncStatusInfo(status)?.let { stringResource(it.labelRes) }

@Composable
fun SyncStatusBadge(
    status: SyncStatus,
    canWrite: Boolean = false,
    onRetry: (() -> Unit)? = null,
    onDiscard: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val info = syncStatusInfo(status) ?: return
    var dialogVisible by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val label = stringResource(info.labelRes)
    val extended = DeptosExtendedTheme.colors
    val containerColor = if (info.isConflict) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        extended.warningContainer
    }
    val contentColor = if (info.isConflict) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        extended.onWarningContainer
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(role = Role.Button) { dialogVisible = true },
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = containerColor,
            contentColor = contentColor,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (info.icon == SyncStatusIcon.CONFLICT) {
                        Icons.Outlined.Warning
                    } else {
                        Icons.Outlined.Refresh
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(text = label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (dialogVisible) {
        AlertDialog(
            onDismissRequest = {
                dialogVisible = false
                confirmDiscard = false
            },
            title = { Text(stringResource(R.string.sync_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(info.explanationRes),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (confirmDiscard) {
                        Text(
                            text = stringResource(R.string.sync_discard_confirm_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Row {
                    if (info.isConflict && canWrite) {
                        if (onRetry != null && !confirmDiscard) {
                            TextButton(
                                onClick = {
                                    dialogVisible = false
                                    confirmDiscard = false
                                    onRetry()
                                },
                            ) {
                                Text(stringResource(R.string.sync_retry))
                            }
                        }
                        if (onDiscard != null) {
                            TextButton(
                                onClick = {
                                    if (confirmDiscard) {
                                        dialogVisible = false
                                        confirmDiscard = false
                                        onDiscard()
                                    } else {
                                        confirmDiscard = true
                                    }
                                },
                            ) {
                                Text(
                                    text = stringResource(
                                        if (confirmDiscard) {
                                            R.string.sync_discard_confirm_button
                                        } else {
                                            R.string.sync_discard_local
                                        },
                                    ),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    if (!confirmDiscard) {
                        TextButton(onClick = { dialogVisible = false }) {
                            Text(stringResource(R.string.sync_close))
                        }
                    }
                }
            },
            dismissButton = if (confirmDiscard) {
                {
                    TextButton(onClick = { confirmDiscard = false }) {
                        Text(stringResource(R.string.sync_discard_cancel))
                    }
                }
            } else {
                null
            },
        )
    }
}

@Composable
fun PropertyKind.label(): String = stringResource(
    when (this) {
        PropertyKind.APARTMENT -> R.string.kind_apartment
        PropertyKind.BUILDING -> R.string.kind_building
        PropertyKind.ROOM -> R.string.kind_room
        PropertyKind.OFFICE -> R.string.kind_office
        PropertyKind.STORE -> R.string.kind_store
        PropertyKind.GARAGE -> R.string.kind_garage
        PropertyKind.PARKING -> R.string.kind_parking
        PropertyKind.LETTERBOX -> R.string.kind_letterbox
    },
)

@Composable
fun LeaseTimeRange.label(): String = stringResource(
    when (this) {
        LeaseTimeRange.HOURS -> R.string.range_hours
        LeaseTimeRange.DAYS -> R.string.range_days
        LeaseTimeRange.WEEKS -> R.string.range_weeks
        LeaseTimeRange.MONTHS -> R.string.range_months
        LeaseTimeRange.YEARS -> R.string.range_years
    },
)

@Composable
fun TenantStatus.label(): String = stringResource(
    when (this) {
        TenantStatus.ACTIVE -> R.string.tenant_status_active
        TenantStatus.TERMINATED -> R.string.tenant_status_terminated
    },
)

@Composable
fun PaymentType.label(): String = stringResource(
    when (this) {
        PaymentType.TRANSFER -> R.string.tenant_payment_transfer
        PaymentType.CARD -> R.string.tenant_payment_card
        PaymentType.CASH -> R.string.tenant_payment_cash
        PaymentType.CHEQUE -> R.string.tenant_payment_cheque
        PaymentType.DIRECT_DEBIT -> R.string.tenant_payment_direct_debit
        PaymentType.OTHER -> R.string.tenant_payment_other
    },
)

@Composable
fun SecurityDepositKind.label(): String = stringResource(
    when (this) {
        SecurityDepositKind.ENTRY -> R.string.tenant_deposit_entry
        SecurityDepositKind.REFUND -> R.string.tenant_deposit_refund
    },
)

@Composable
fun RentStatus.label(): String = stringResource(
    when (this) {
        RentStatus.PAID -> R.string.rent_status_paid
        RentStatus.PARTIALLY_PAID -> R.string.rent_status_partially_paid
        RentStatus.UNPAID -> R.string.rent_status_unpaid
        RentStatus.NOT_DUE -> R.string.rent_status_not_due
    },
)
