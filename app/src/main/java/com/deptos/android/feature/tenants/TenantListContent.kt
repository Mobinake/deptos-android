package com.deptos.android.feature.tenants

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.tabular

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TenantListScreen(
    state: TenantsUiState,
    onQueryChange: (String) -> Unit,
    onStatusChange: (TenantStatus?) -> Unit,
    onBuildingChange: (Int?) -> Unit,
    onSortChange: (TenantSortOrder) -> Unit,
    onClearFilters: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onClearError: () -> Unit,
) {
    var filtersSheetOpen by rememberSaveable { mutableStateOf(false) }
    val activeFilterCount = (if (state.statusFilter != null) 1 else 0) +
        (if (state.buildingFilterId != null) 1 else 0)
    val filtersChipLabel = if (activeFilterCount > 0) {
        stringResource(R.string.filters_button_count, activeFilterCount)
    } else {
        stringResource(R.string.filters_button)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                label = { Text(stringResource(R.string.tenants_search)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = if (state.query.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.search_clear_content_description),
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = activeFilterCount > 0 || state.sortOrder != TenantSortOrder.NAME_ASC,
                    onClick = { filtersSheetOpen = true },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_filter),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text(filtersChipLabel, maxLines = 1) },
                )
                FilterChip(
                    selected = state.statusFilter == TenantStatus.ACTIVE,
                    onClick = {
                        onStatusChange(
                            if (state.statusFilter == TenantStatus.ACTIVE) null else TenantStatus.ACTIVE,
                        )
                    },
                    label = { Text(TenantStatus.ACTIVE.label(), maxLines = 1) },
                )
            }
            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = onClearError,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.tenant_cancel))
                    }
                }
            }
            if (state.loading) {
                val loadingDescription = stringResource(R.string.loading_content_description)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.semantics { contentDescription = loadingDescription },
                    )
                }
            } else if (state.tenants.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                ) {
                    item(key = "empty") {
                        val actionLabel: String?
                        val onAction: (() -> Unit)?
                        when {
                            state.hasAnyData && state.hasActiveFilters -> {
                                actionLabel = stringResource(R.string.tenants_clear_filters)
                                onAction = onClearFilters
                            }
                            !state.hasAnyData && state.canWrite -> {
                                actionLabel = stringResource(R.string.tenant_new)
                                onAction = onCreate
                            }
                            else -> {
                                actionLabel = null
                                onAction = null
                            }
                        }
                        EmptyStateCard(
                            title = stringResource(R.string.tenants_empty_title),
                            description = stringResource(
                                if (state.hasAnyData) R.string.tenants_empty else R.string.tenants_empty_no_data,
                            ),
                            iconRes = R.drawable.ic_contract,
                            actionLabel = actionLabel,
                            onAction = onAction,
                        )
                    }
                }
            } else {
                val propertyNamesById = remember(state.properties) {
                    state.properties.mapNotNull { prop -> prop.serverId?.let { it to prop.name } }.toMap()
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.tenants, key = { it.localId }) { tenant ->
                        val assignedNames = tenant.properties.mapNotNull { propertyNamesById[it.propertyId] }
                        TenantCard(
                            tenant = tenant,
                            propertyNames = assignedNames,
                            canWrite = state.canWrite,
                            onClick = { onOpen(tenant.localId) },
                            onRetry = { onRetry(tenant.localId) },
                            onDiscard = { onDiscard(tenant.localId) },
                        )
                    }
                }
            }
        }

        if (state.canWrite) {
            FloatingActionButton(
                onClick = onCreate,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.tenant_new),
                )
            }
        }
    }

    if (filtersSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { filtersSheetOpen = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.filters_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.filters_status_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.statusFilter == null,
                        onClick = { onStatusChange(null) },
                        label = { Text(stringResource(R.string.tenants_filter_all)) },
                    )
                    TenantStatus.entries.forEach { status ->
                        FilterChip(
                            selected = state.statusFilter == status,
                            onClick = { onStatusChange(status) },
                            label = { Text(status.label()) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.filters_sort_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TenantSortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = state.sortOrder == order,
                            onClick = { onSortChange(order) },
                            label = { Text(tenantSortLabel(order)) },
                        )
                    }
                }
                if (state.buildings.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.filters_building_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.buildingFilterId == null,
                            onClick = { onBuildingChange(null) },
                            label = { Text(stringResource(R.string.properties_building_all)) },
                        )
                        state.buildings.forEach { building ->
                            val buildingId = building.serverId ?: return@forEach
                            FilterChip(
                                selected = state.buildingFilterId == buildingId,
                                onClick = { onBuildingChange(buildingId) },
                                label = { Text(building.name) },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            onClearFilters()
                            onSortChange(TenantSortOrder.NAME_ASC)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.tenants_clear_filters))
                    }
                    Button(
                        onClick = { filtersSheetOpen = false },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.filters_apply))
                    }
                }
            }
        }
    }
}

@Composable
private fun TenantCard(
    tenant: Tenant,
    propertyNames: List<String>,
    canWrite: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tenant.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TenantStatusPill(status = tenant.status)
            }
            if (propertyNames.isNotEmpty()) {
                Text(
                    text = propertyNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = listOfNotNull(
                tenant.reference?.takeIf { it.isNotBlank() },
                tenant.city?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${formatDisplayDate(tenant.beginDate)} → ${formatDisplayDate(tenant.endDate)}",
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (tenant.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(
                    status = tenant.syncStatus,
                    canWrite = canWrite,
                    onRetry = onRetry,
                    onDiscard = onDiscard,
                )
            }
        }
    }
}
