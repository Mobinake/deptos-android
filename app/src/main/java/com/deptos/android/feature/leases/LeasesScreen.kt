package com.deptos.android.feature.leases

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.CollapsibleSection
import com.deptos.android.ui.DeleteCheckDialog
import com.deptos.android.ui.DuplicateResourceKind
import com.deptos.android.ui.DuplicateWarningBanner
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.FormErrorScroller
import com.deptos.android.ui.LabeledCheckboxRow
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular

@Composable
fun LeasesScreen(viewModel: LeasesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current
    val savedMessage = stringResource(R.string.lease_saved)
    val deletedMessage = stringResource(R.string.lease_deleted)
    LaunchedEffect(state.saved) {
        if (state.saved) {
            snackbar?.showSnackbar(savedMessage)
            viewModel.consumeSaved()
        }
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) {
            snackbar?.showSnackbar(deletedMessage)
            viewModel.consumeDeleted()
        }
    }
    when {
        state.formVisible -> {
            LeaseFormScreen(
                state = state,
                onFormChange = viewModel::onFormChange,
                onSubmit = viewModel::submit,
                onBack = viewModel::closeForm,
                onRequestDelete = viewModel::requestDelete,
                onConfirmDelete = viewModel::confirmDelete,
                onCancelDelete = viewModel::cancelDelete,
            )
        }
        state.detailVisible -> {
            LeaseDetailScreen(
                state = state,
                onBack = viewModel::closeDetail,
                onRetry = viewModel::retryConflict,
                onDiscard = viewModel::discardLocalChange,
            )
        }
        else -> {
            LeaseListScreen(
                state = state,
                onQueryChange = viewModel::onQueryChange,
                onActiveFilterChange = viewModel::onActiveFilterChange,
                onSortOrderChange = viewModel::onSortOrderChange,
                onClearFilters = viewModel::clearFilters,
                onCreate = viewModel::openCreateForm,
                onOpen = viewModel::openLease,
                onRetry = viewModel::retryConflict,
                onDiscard = viewModel::discardLocalChange,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LeaseListScreen(
    state: LeasesUiState,
    onQueryChange: (String) -> Unit,
    onActiveFilterChange: (LeaseStatusFilter) -> Unit,
    onSortOrderChange: (LeaseSortOrder) -> Unit,
    onClearFilters: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (Lease) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    var sortSheetOpen by rememberSaveable { mutableStateOf(false) }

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
                label = { Text(stringResource(R.string.leases_search)) },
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
                    selected = state.sortOrder != LeaseSortOrder.NAME_ASC,
                    onClick = { sortSheetOpen = true },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_filter),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text(leaseSortLabel(state.sortOrder), maxLines = 1) },
                )
                LeaseStatusFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = state.activeFilter == filter,
                        onClick = { onActiveFilterChange(filter) },
                        label = { Text(leaseStatusFilterLabel(filter), maxLines = 1) },
                    )
                }
            }
            if (!state.canWrite) {
                Text(
                    text = stringResource(R.string.leases_collaborator_readonly_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.error?.let { error ->
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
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
            } else if (state.leases.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                ) {
                    item(key = "empty") {
                        val actionLabel: String?
                        val onAction: (() -> Unit)?
                        when {
                            state.hasAnyData && state.hasActiveFilters -> {
                                actionLabel = stringResource(R.string.leases_clear_filters)
                                onAction = onClearFilters
                            }
                            !state.hasAnyData && state.canWrite -> {
                                actionLabel = stringResource(R.string.lease_new)
                                onAction = onCreate
                            }
                            else -> {
                                actionLabel = null
                                onAction = null
                            }
                        }
                        EmptyStateCard(
                            title = stringResource(R.string.leases_empty_title),
                            description = stringResource(
                                if (state.hasAnyData) R.string.leases_empty else R.string.leases_empty_no_data,
                            ),
                            iconRes = R.drawable.ic_contract,
                            actionLabel = actionLabel,
                            onAction = onAction,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.leases, key = { it.localId }) { lease ->
                        LeaseCard(
                            lease = lease,
                            canWrite = state.canWrite,
                            onClick = { onOpen(lease) },
                            onRetry = { onRetry(lease.localId) },
                            onDiscard = { onDiscard(lease.localId) },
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
                    contentDescription = stringResource(R.string.lease_new),
                )
            }
        }
    }

    if (sortSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sortSheetOpen = false },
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
                    text = stringResource(R.string.filters_sort_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LeaseSortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = state.sortOrder == order,
                            onClick = { onSortOrderChange(order) },
                            label = { Text(leaseSortLabel(order)) },
                        )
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
                            onSortOrderChange(LeaseSortOrder.NAME_ASC)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.leases_clear_filters))
                    }
                    Button(
                        onClick = { sortSheetOpen = false },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeaseCard(
    lease: Lease,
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
                    text = lease.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LeaseStatusPill(active = lease.active)
            }
            if (!lease.description.isNullOrBlank()) {
                Text(
                    text = lease.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Text(
                        text = stringResource(
                            R.string.lease_terms_summary,
                            lease.numberOfTerms,
                            lease.timeRange.label(),
                        ),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (lease.autoRenew) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.lease_auto_renew_label),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (lease.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(
                    status = lease.syncStatus,
                    canWrite = canWrite,
                    onRetry = onRetry,
                    onDiscard = onDiscard,
                )
            }
        }
    }
}

@Composable
private fun LeaseStatusPill(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val extended = DeptosExtendedTheme.colors
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (active) {
            extended.successContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (active) {
            extended.onSuccessContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
    ) {
        Text(
            text = stringResource(
                if (active) R.string.lease_active_label else R.string.lease_inactive_label,
            ),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun LeaseDetailScreen(
    state: LeasesUiState,
    onBack: () -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(R.string.lease_detail_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!state.canWrite) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Text(
                    text = stringResource(R.string.lease_owner_only_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        val lease = state.detailLease
        if (lease == null) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier.semantics { contentDescription = loadingDescription },
            )
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = lease.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        LeaseStatusPill(active = lease.active)
                    }
                    if (!lease.description.isNullOrBlank()) {
                        LeaseDetailLine(stringResource(R.string.lease_description), lease.description)
                    }
                    LeaseDetailLine(
                        stringResource(R.string.lease_number_of_terms),
                        lease.numberOfTerms.toString(),
                        tabular = true,
                    )
                    LeaseDetailLine(stringResource(R.string.lease_time_range), lease.timeRange.label())
                    if (lease.autoRenew) {
                        LeaseDetailLine(
                            stringResource(R.string.lease_auto_renew),
                            stringResource(R.string.lease_auto_renew_label),
                        )
                    }
                    if (lease.syncStatus != SyncStatus.SYNCED) {
                        SyncStatusBadge(
                            status = lease.syncStatus,
                            canWrite = state.canWrite,
                            onRetry = if (state.canWrite) {
                                { onRetry(lease.localId) }
                            } else {
                                null
                            },
                            onDiscard = if (state.canWrite) {
                                { onDiscard(lease.localId) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaseDetailLine(
    label: String,
    value: String,
    tabular: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (tabular) {
                MaterialTheme.typography.bodyMedium.tabular()
            } else {
                MaterialTheme.typography.bodyMedium
            },
        )
    }
}

@Composable
private fun leaseStatusFilterLabel(filter: LeaseStatusFilter): String = stringResource(
    when (filter) {
        LeaseStatusFilter.ALL -> R.string.leases_filter_all
        LeaseStatusFilter.ACTIVE -> R.string.leases_active_only
        LeaseStatusFilter.INACTIVE -> R.string.leases_filter_inactive
    },
)

@Composable
private fun leaseSortLabel(order: LeaseSortOrder): String = stringResource(
    when (order) {
        LeaseSortOrder.NAME_ASC -> R.string.sort_name_asc
        LeaseSortOrder.NAME_DESC -> R.string.sort_name_desc
        LeaseSortOrder.TERMS_DESC -> R.string.sort_terms_desc
    },
)

private enum class LeaseFormSection(val titleRes: Int, val defaultExpanded: Boolean) {
    GENERAL(R.string.lease_section_general, true),
    CONDITIONS(R.string.lease_section_conditions, true),
}

private const val KEY_LEASE_NAME = "lease_name"
private const val KEY_LEASE_TERMS = "lease_terms"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LeaseFormScreen(
    state: LeasesUiState,
    onFormChange: (LeaseForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onRequestDelete: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving && !state.deleting
    val countLabels = remember {
        mapOf(
            "tenants_total" to R.string.delete_count_tenants_total,
            "active_tenants" to R.string.delete_count_active_tenants,
            "terminated_tenants" to R.string.delete_count_terminated_tenants,
        )
    }
    val initialForm = remember(state.editingLocalId) { state.form }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val hasChanges = form != initialForm
    val defaultMask = LeaseFormSection.entries.fold(0) { mask, section ->
        if (section.defaultExpanded) mask or (1 shl section.ordinal) else mask
    }
    var expandedMask by rememberSaveable(state.editingLocalId) { mutableStateOf(defaultMask) }
    val errorScroller = remember { FormErrorScroller() }
    val focusManager = LocalFocusManager.current
    fun sectionExpanded(section: LeaseFormSection): Boolean = expandedMask and (1 shl section.ordinal) != 0
    fun toggleSection(section: LeaseFormSection) {
        expandedMask = expandedMask xor (1 shl section.ordinal)
    }
    fun expandSection(section: LeaseFormSection) {
        expandedMask = expandedMask or (1 shl section.ordinal)
    }
    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(enabled = true) {
        if (!state.saving && !state.deleting) requestBack()
    }
    val firstError = form.firstErrorField(state.nameError, state.termsError)
    LaunchedEffect(firstError) {
        val field = firstError ?: return@LaunchedEffect
        val target = when (field) {
            LeaseFormField.NAME -> LeaseFormSection.GENERAL to KEY_LEASE_NAME
            LeaseFormField.NUMBER_OF_TERMS -> LeaseFormSection.CONDITIONS to KEY_LEASE_TERMS
        }
        expandSection(target.first)
        errorScroller.scrollTo(target.second)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = requestBack,
                enabled = !state.saving && !state.deleting,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(
                    if (state.editingLocalId == null) R.string.lease_new else R.string.lease_edit,
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        state.duplicateWarning?.let { warning ->
            DuplicateWarningBanner(
                warning = warning,
                resourceKind = DuplicateResourceKind.LEASE,
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.lease_section_general),
            expanded = sectionExpanded(LeaseFormSection.GENERAL),
            onToggle = { toggleSection(LeaseFormSection.GENERAL) },
            hasError = state.nameError,
        ) {
            OutlinedTextField(
                value = form.name,
                onValueChange = { onFormChange(form.copy(name = it)) },
                label = { Text(stringResource(R.string.lease_name)) },
                enabled = enabled,
                singleLine = true,
                isError = state.nameError,
                supportingText = if (state.nameError) {
                    { Text(stringResource(R.string.lease_error_name)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    onDone = { focusManager.clearFocus() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(errorScroller.requester(KEY_LEASE_NAME)),
            )
            OutlinedTextField(
                value = form.description,
                onValueChange = { onFormChange(form.copy(description = it)) },
                label = { Text(stringResource(R.string.lease_description)) },
                enabled = enabled,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.lease_section_conditions),
            expanded = sectionExpanded(LeaseFormSection.CONDITIONS),
            onToggle = { toggleSection(LeaseFormSection.CONDITIONS) },
            hasError = state.termsError,
        ) {
            OutlinedTextField(
                value = form.numberOfTerms,
                onValueChange = { onFormChange(form.copy(numberOfTerms = it)) },
                label = { Text(stringResource(R.string.lease_number_of_terms)) },
                enabled = enabled,
                singleLine = true,
                isError = state.termsError,
                supportingText = if (state.termsError) {
                    { Text(stringResource(R.string.lease_error_terms)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(errorScroller.requester(KEY_LEASE_TERMS)),
            )
            Text(
                text = stringResource(R.string.lease_time_range),
                style = MaterialTheme.typography.labelLarge,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LeaseTimeRange.entries.forEach { range ->
                    FilterChip(
                        selected = form.timeRange == range.wire,
                        onClick = { onFormChange(form.copy(timeRange = range.wire)) },
                        label = { Text(range.label()) },
                        enabled = enabled,
                    )
                }
            }
            LabeledCheckboxRow(
                label = stringResource(R.string.lease_active),
                checked = form.active,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.copy(active = it)) },
            )
            LabeledCheckboxRow(
                label = stringResource(R.string.lease_auto_renew),
                checked = form.autoRenew,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.copy(autoRenew = it)) },
            )
        }
        state.error?.let { error ->
            Text(
                text = error.messageText(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.canWrite) {
            Button(
                onClick = onSubmit,
                enabled = !state.saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        when {
                            state.saving -> R.string.lease_saving
                            state.duplicateWarning != null -> R.string.duplicate_warning_save_anyway
                            else -> R.string.lease_save
                        },
                    ),
                )
            }
        }
        if (state.editingLocalId != null && state.canWrite) {
            TextButton(
                onClick = { state.editingLocalId?.let(onRequestDelete) },
                enabled = !state.deleting,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.lease_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (state.deleteCheckVisible && state.editingLocalId != null) {
        DeleteCheckDialog(
            title = stringResource(R.string.lease_delete),
            intro = stringResource(R.string.lease_delete_confirm),
            confirmLabel = stringResource(R.string.lease_confirm_delete),
            cancelLabel = stringResource(R.string.lease_cancel),
            check = state.deleteCheck,
            loading = state.deleteCheckLoading,
            failure = state.deleteCheckError,
            blockedFallback = stringResource(R.string.delete_check_blocked_fallback),
            unverifiedMessage = stringResource(R.string.delete_check_unverified),
            countLabels = countLabels,
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
        )
    }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.form_discard_title)) },
            text = { Text(stringResource(R.string.form_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) {
                    Text(stringResource(R.string.form_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.form_discard_cancel))
                }
            },
        )
    }
}
