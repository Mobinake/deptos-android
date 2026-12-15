package com.deptos.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.deptos.android.R
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus

@Composable
fun syncStatusLabel(status: SyncStatus): String? = when (status) {
    SyncStatus.SYNCED -> null
    SyncStatus.PENDING_CREATE -> stringResource(R.string.sync_pending_create)
    SyncStatus.PENDING_UPDATE -> stringResource(R.string.sync_pending_update)
    SyncStatus.FAILED_CONFLICT -> stringResource(R.string.sync_failed_conflict)
}

@Composable
fun SyncStatusBadge(status: SyncStatus) {
    val label = syncStatusLabel(status) ?: return
    val color: Color = if (status == SyncStatus.FAILED_CONFLICT) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    Text(
        text = label,
        color = color,
        style = MaterialTheme.typography.labelMedium,
    )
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
