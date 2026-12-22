package com.deptos.android.feature.properties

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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.CollapsibleSection
import com.deptos.android.ui.ContactAction
import com.deptos.android.ui.ContactActionsRow
import com.deptos.android.ui.DeleteCheckDialog
import com.deptos.android.ui.DuplicateResourceKind
import com.deptos.android.ui.DuplicateWarningBanner
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.FormErrorScroller
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.copyActions
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.phoneActions
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular

@Composable
fun PropertiesScreen(viewModel: PropertiesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current
    val savedMessage = stringResource(R.string.property_saved)
    val deletedMessage = stringResource(R.string.property_deleted)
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
            PropertyFormScreen(
                state = state,
                onFormChange = viewModel::onFormChange,
                onSubmit = viewModel::submit,
                onBack = viewModel::closeForm,
                onClearError = viewModel::clearError,
            )
        }
        state.detailLocalId != null -> {
            BackHandler(enabled = true) { viewModel.closeDetail() }
            PropertyDetailScreen(
                state = state,
                onBack = viewModel::closeDetail,
                onEdit = viewModel::openEditForm,
                onDuplicate = viewModel::openDuplicateForm,
                onRequestDelete = viewModel::requestDelete,
                onConfirmDelete = viewModel::confirmDelete,
                onCancelDelete = viewModel::cancelDelete,
                onRetry = viewModel::retryConflict,
                onDiscard = viewModel::discardLocalChange,
                onClearError = viewModel::clearError,
            )
        }
        else -> PropertyListScreen(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onKindChange = viewModel::onKindFilterChange,
            onStatusChange = viewModel::onStatusFilterChange,
            onBuildingChange = viewModel::onBuildingFilterChange,
            onFloorChange = viewModel::onFloorFilterChange,
            onSortChange = viewModel::onSortOrderChange,
            onClearFilters = viewModel::clearFilters,
            onCreate = viewModel::openCreateForm,
            onOpen = viewModel::openDetail,
            onRetry = viewModel::retryConflict,
            onDiscard = viewModel::discardLocalChange,
            onClearError = viewModel::clearError,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PropertyListScreen(
    state: PropertiesUiState,
    onQueryChange: (String) -> Unit,
    onKindChange: (PropertyKind?) -> Unit,
    onStatusChange: (PropertyStatusFilter) -> Unit,
    onBuildingChange: (Int?) -> Unit,
    onFloorChange: (String) -> Unit,
    onSortChange: (PropertySortOrder) -> Unit,
    onClearFilters: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onClearError: () -> Unit,
) {
    var filtersSheetOpen by rememberSaveable { mutableStateOf(false) }
    val filterBuildings = remember(state.buildings) { state.buildings.filter { it.serverId != null } }
    val activeFilterCount = (if (state.kindFilter != null) 1 else 0) +
        (if (state.statusFilter != PropertyStatusFilter.ALL) 1 else 0) +
        (if (state.buildingFilterId != null) 1 else 0) +
        (if (state.floorFilter.isNotBlank()) 1 else 0)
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
                label = { Text(stringResource(R.string.properties_search)) },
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
                    selected = activeFilterCount > 0 || state.sortOrder != PropertySortOrder.NAME_ASC,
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
                    selected = state.statusFilter == PropertyStatusFilter.VACANT,
                    onClick = {
                        onStatusChange(
                            if (state.statusFilter == PropertyStatusFilter.VACANT) {
                                PropertyStatusFilter.ALL
                            } else {
                                PropertyStatusFilter.VACANT
                            },
                        )
                    },
                    label = { Text(propertyStatusFilterLabel(PropertyStatusFilter.VACANT), maxLines = 1) },
                )
                FilterChip(
                    selected = state.statusFilter == PropertyStatusFilter.OCCUPIED,
                    onClick = {
                        onStatusChange(
                            if (state.statusFilter == PropertyStatusFilter.OCCUPIED) {
                                PropertyStatusFilter.ALL
                            } else {
                                PropertyStatusFilter.OCCUPIED
                            },
                        )
                    },
                    label = { Text(propertyStatusFilterLabel(PropertyStatusFilter.OCCUPIED), maxLines = 1) },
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
                        Text(stringResource(R.string.property_cancel))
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
            } else if (state.properties.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                ) {
                    item(key = "empty") {
                        val actionLabel: String?
                        val onAction: (() -> Unit)?
                        when {
                            state.hasAnyData && state.hasActiveFilters -> {
                                actionLabel = stringResource(R.string.properties_clear_filters)
                                onAction = onClearFilters
                            }
                            !state.hasAnyData && state.canWrite -> {
                                actionLabel = stringResource(R.string.property_new)
                                onAction = onCreate
                            }
                            else -> {
                                actionLabel = null
                                onAction = null
                            }
                        }
                        EmptyStateCard(
                            title = stringResource(R.string.properties_empty_title),
                            description = stringResource(
                                if (state.hasAnyData) R.string.properties_empty else R.string.properties_empty_no_data,
                            ),
                            iconRes = R.drawable.ic_building,
                            actionLabel = actionLabel,
                            onAction = onAction,
                        )
                    }
                }
            } else {
                val buildingNames = remember(state.buildings) {
                    state.buildings.mapNotNull { b -> b.serverId?.let { it to b.name } }.toMap()
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.properties, key = { it.localId }) { property ->
                        PropertyCard(
                            property = property,
                            buildingName = property.parentId?.let(buildingNames::get),
                            currencySymbol = state.currencySymbol,
                            canWrite = state.canWrite,
                            onClick = { onOpen(property.localId) },
                            onRetry = { onRetry(property.localId) },
                            onDiscard = { onDiscard(property.localId) },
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
                    contentDescription = stringResource(R.string.property_new),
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
                    text = stringResource(R.string.filters_kind_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.kindFilter == null,
                        onClick = { onKindChange(null) },
                        label = { Text(stringResource(R.string.properties_filter_all)) },
                    )
                    PropertyKind.entries.forEach { kind ->
                        FilterChip(
                            selected = state.kindFilter == kind,
                            onClick = { onKindChange(kind) },
                            label = { Text(kind.label()) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.filters_status_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PropertyStatusFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.statusFilter == filter,
                            onClick = { onStatusChange(filter) },
                            label = { Text(propertyStatusFilterLabel(filter)) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.filters_sort_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PropertySortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = state.sortOrder == order,
                            onClick = { onSortChange(order) },
                            label = { Text(propertySortLabel(order)) },
                        )
                    }
                }
                if (filterBuildings.isNotEmpty()) {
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
                        filterBuildings.forEach { building ->
                            val buildingId = building.serverId ?: return@forEach
                            FilterChip(
                                selected = state.buildingFilterId == buildingId,
                                onClick = { onBuildingChange(buildingId) },
                                label = { Text(building.name) },
                            )
                        }
                    }
                }
                if (state.availableFloors.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.filters_floor_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.floorFilter.isBlank(),
                            onClick = { onFloorChange("") },
                            label = { Text(stringResource(R.string.properties_floor_all)) },
                        )
                        state.availableFloors.forEach { floor ->
                            FilterChip(
                                selected = state.floorFilter.equals(floor, ignoreCase = true),
                                onClick = { onFloorChange(floor) },
                                label = { Text(stringResource(R.string.property_floor_short, floor)) },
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
                            onSortChange(PropertySortOrder.NAME_ASC)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.properties_clear_filters))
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
private fun PropertyCard(
    property: Property,
    buildingName: String?,
    currencySymbol: String,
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
                    text = property.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                PropertyStatusPill(status = property.status)
            }
            val floorLabel = property.floor?.trim()?.takeIf { it.isNotEmpty() }?.let {
                stringResource(R.string.property_floor_short, it)
            }
            val subtitle = listOfNotNull(
                buildingName,
                floorLabel,
                property.type.label(),
                property.city?.trim()?.takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val priceText = property.price
                ?.takeIf { it.isNotBlank() }
                ?.let { MoneyFormat.format(MoneyFormat.parse(it), currencySymbol) }
                ?: "—"
            Text(
                text = priceText,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (property.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(
                    status = property.syncStatus,
                    canWrite = canWrite,
                    onRetry = onRetry,
                    onDiscard = onDiscard,
                )
            }
        }
    }
}

@Composable
private fun PropertyStatusPill(
    status: String,
    modifier: Modifier = Modifier,
) {
    val extended = DeptosExtendedTheme.colors
    val isOccupied = status == Property.STATUS_OCCUPIED
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (isOccupied) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            extended.successContainer
        },
        contentColor = if (isOccupied) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            extended.onSuccessContainer
        },
    ) {
        Text(
            text = propertyStatusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun propertyStatusLabel(status: String): String = stringResource(
    if (status == Property.STATUS_OCCUPIED) {
        R.string.property_status_occupied
    } else {
        R.string.property_status_vacant
    },
)

@Composable
private fun propertyStatusFilterLabel(filter: PropertyStatusFilter): String = stringResource(
    when (filter) {
        PropertyStatusFilter.ALL -> R.string.search_filter_all
        PropertyStatusFilter.VACANT -> R.string.property_status_vacant
        PropertyStatusFilter.OCCUPIED -> R.string.property_status_occupied
    },
)

@Composable
private fun propertySortLabel(order: PropertySortOrder): String = stringResource(
    when (order) {
        PropertySortOrder.NAME_ASC -> R.string.sort_name_asc
        PropertySortOrder.NAME_DESC -> R.string.sort_name_desc
        PropertySortOrder.PRICE_ASC -> R.string.sort_price_asc
        PropertySortOrder.PRICE_DESC -> R.string.sort_price_desc
    },
)

private enum class PropertyFormSection(val titleRes: Int, val defaultExpanded: Boolean) {
    GENERAL(R.string.property_section_general, true),
    DETAILS(R.string.property_section_details, true),
    CONTACT(R.string.property_section_contact, false),
    LOCATION(R.string.property_section_location, false),
}

private const val KEY_PROPERTY_NAME = "property_name"
private const val KEY_PROPERTY_FLOOR = "property_floor"
private const val KEY_PROPERTY_SURFACE = "property_surface"
private const val KEY_PROPERTY_PRICE = "property_price"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PropertyFormScreen(
    state: PropertiesUiState,
    onFormChange: (PropertyForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving
    val initialForm = remember(state.editingLocalId) { state.form }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val hasChanges = form != initialForm
    val defaultMask = PropertyFormSection.entries.fold(0) { mask, section ->
        if (section.defaultExpanded) mask or (1 shl section.ordinal) else mask
    }
    var expandedMask by rememberSaveable(state.editingLocalId) { mutableStateOf(defaultMask) }
    val errorScroller = remember { FormErrorScroller() }
    fun sectionExpanded(section: PropertyFormSection): Boolean = expandedMask and (1 shl section.ordinal) != 0
    fun toggleSection(section: PropertyFormSection) {
        expandedMask = expandedMask xor (1 shl section.ordinal)
    }
    fun expandSection(section: PropertyFormSection) {
        expandedMask = expandedMask or (1 shl section.ordinal)
    }
    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(enabled = true) {
        if (!state.saving) requestBack()
    }
    val firstError = form.firstErrorField(
        nameError = state.nameError,
        floorError = state.floorError,
        surfaceError = state.surfaceError,
        priceError = state.priceError,
    )
    LaunchedEffect(firstError) {
        val field = firstError ?: return@LaunchedEffect
        val target = when (field) {
            PropertyFormField.NAME -> PropertyFormSection.GENERAL to KEY_PROPERTY_NAME
            PropertyFormField.FLOOR -> PropertyFormSection.GENERAL to KEY_PROPERTY_FLOOR
            PropertyFormField.SURFACE -> PropertyFormSection.DETAILS to KEY_PROPERTY_SURFACE
            PropertyFormField.PRICE -> PropertyFormSection.DETAILS to KEY_PROPERTY_PRICE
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
                enabled = !state.saving,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(
                    if (state.editingLocalId == null) R.string.property_new else R.string.property_edit,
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
                resourceKind = DuplicateResourceKind.PROPERTY,
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.property_section_general),
            expanded = sectionExpanded(PropertyFormSection.GENERAL),
            onToggle = { toggleSection(PropertyFormSection.GENERAL) },
            hasError = state.nameError || state.floorError,
        ) {
            PropertyField(
                value = form.name,
                label = stringResource(R.string.property_name),
                enabled = enabled,
                imeAction = ImeAction.Next,
                error = if (state.nameError) stringResource(R.string.property_error_name) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_PROPERTY_NAME)),
                onChange = { onFormChange(form.copy(name = it)) },
            )
            Text(
                text = stringResource(R.string.property_kind),
                style = MaterialTheme.typography.labelLarge,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PropertyKind.entries.forEach { kind ->
                    FilterChip(
                        selected = form.kind == kind.wire,
                        onClick = {
                            onFormChange(
                                if (kind == PropertyKind.BUILDING) {
                                    form.copy(kind = kind.wire, parentId = null)
                                } else {
                                    form.copy(kind = kind.wire)
                                },
                            )
                        },
                        label = { Text(kind.label()) },
                        enabled = enabled,
                    )
                }
            }
            if (form.kind != PropertyKind.BUILDING.wire) {
                val parentCandidates = remember(state.buildings) {
                    state.buildings.filter { it.serverId != null }
                }
                if (parentCandidates.isNotEmpty()) {
                    ParentBuildingDropdown(
                        buildings = parentCandidates,
                        selectedParentId = form.parentId,
                        enabled = enabled,
                        onSelect = { building -> onFormChange(form.withParentBuilding(building)) },
                    )
                }
                PropertyField(
                    value = form.floor,
                    label = stringResource(R.string.property_floor),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                    error = if (state.floorError) stringResource(R.string.property_error_floor) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_PROPERTY_FLOOR)),
                    onChange = { onFormChange(form.copy(floor = it)) },
                )
            }
            PropertyField(
                value = form.description,
                label = stringResource(R.string.property_description),
                enabled = enabled,
                imeAction = ImeAction.Done,
                onChange = { onFormChange(form.copy(description = it)) },
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.property_section_details),
            expanded = sectionExpanded(PropertyFormSection.DETAILS),
            onToggle = { toggleSection(PropertyFormSection.DETAILS) },
            hasError = state.surfaceError || state.priceError,
        ) {
            PropertyField(
                value = form.surface,
                label = stringResource(R.string.property_surface),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
                error = if (state.surfaceError) stringResource(R.string.property_error_surface) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_PROPERTY_SURFACE)),
                onChange = { onFormChange(form.copy(surface = it)) },
            )
            PropertyField(
                value = form.price,
                label = stringResource(R.string.property_price),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
                error = if (state.priceError) stringResource(R.string.property_error_price) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_PROPERTY_PRICE)),
                onChange = { onFormChange(form.copy(price = it)) },
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.property_section_contact),
            expanded = sectionExpanded(PropertyFormSection.CONTACT),
            onToggle = { toggleSection(PropertyFormSection.CONTACT) },
        ) {
            PropertyField(
                value = form.phone,
                label = stringResource(R.string.property_phone),
                enabled = enabled,
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(phone = it)) },
            )
            PropertyField(
                value = form.digicode,
                label = stringResource(R.string.property_digicode),
                enabled = enabled,
                imeAction = ImeAction.Done,
                onChange = { onFormChange(form.copy(digicode = it)) },
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.property_section_location),
            expanded = sectionExpanded(PropertyFormSection.LOCATION),
            onToggle = { toggleSection(PropertyFormSection.LOCATION) },
        ) {
            PropertyField(
                value = form.street1,
                label = stringResource(R.string.property_street1),
                enabled = enabled,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(street1 = it)) },
            )
            PropertyField(
                value = form.street2,
                label = stringResource(R.string.property_street2),
                enabled = enabled,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(street2 = it)) },
            )
            PropertyField(
                value = form.zipCode,
                label = stringResource(R.string.property_zip),
                enabled = enabled,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(zipCode = it)) },
            )
            PropertyField(
                value = form.city,
                label = stringResource(R.string.property_city),
                enabled = enabled,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(city = it)) },
            )
            PropertyField(
                value = form.state,
                label = stringResource(R.string.property_state),
                enabled = enabled,
                imeAction = ImeAction.Next,
                onChange = { onFormChange(form.copy(state = it)) },
            )
            PropertyField(
                value = form.country,
                label = stringResource(R.string.property_country),
                enabled = enabled,
                imeAction = ImeAction.Done,
                onChange = { onFormChange(form.copy(country = it)) },
            )
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onClearError,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.property_cancel))
                }
            }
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
                            state.saving -> R.string.property_saving
                            state.duplicateWarning != null -> R.string.duplicate_warning_save_anyway
                            else -> R.string.property_save
                        },
                    ),
                )
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PropertyDetailScreen(
    state: PropertiesUiState,
    onBack: () -> Unit,
    onEdit: (Property) -> Unit,
    onDuplicate: (Property) -> Unit,
    onRequestDelete: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onClearError: () -> Unit,
) {
    val property = state.detail
    val countLabels = remember {
        mapOf(
            "tenant_assignments" to R.string.delete_count_tenant_assignments,
            "active_tenants" to R.string.delete_count_active_tenants,
        )
    }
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
                enabled = !state.deleting,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(R.string.property_detail),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onClearError,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.property_cancel))
                }
            }
        }
        if (property == null) {
            Text(
                text = stringResource(R.string.property_not_found),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val formattedPrice = property.price
                ?.takeIf { it.isNotBlank() }
                ?.let { MoneyFormat.format(MoneyFormat.parse(it), state.currencySymbol) }
                .orEmpty()
            val parentBuildingName = property.parentId?.let { parentId ->
                state.buildings.firstOrNull { it.serverId == parentId }?.name
            }

            // Hero Summary Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = property.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        PropertyStatusPill(status = property.status)
                    }
                    if (formattedPrice.isNotEmpty()) {
                        Text(
                            text = "${stringResource(R.string.property_detail_base_price_label)}: $formattedPrice",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (property.syncStatus != SyncStatus.SYNCED) {
                        SyncStatusBadge(
                            status = property.syncStatus,
                            canWrite = state.canWrite,
                            onRetry = if (state.canWrite) {
                                { onRetry(property.localId) }
                            } else {
                                null
                            },
                            onDiscard = if (state.canWrite) {
                                { onDiscard(property.localId) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            // General Information Card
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
                    Text(
                        text = stringResource(R.string.property_detail_general_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    DetailRow(stringResource(R.string.property_kind), property.type.label())
                    DetailRow(stringResource(R.string.property_parent_building), parentBuildingName.orEmpty())
                    DetailRow(stringResource(R.string.property_floor), property.floor.orEmpty())
                    DetailRow(stringResource(R.string.property_surface), property.surface.orEmpty(), tabular = true)
                    DetailRow(stringResource(R.string.property_description), property.description.orEmpty())
                }
            }

            // Location and Pricing Card
            val hasLocationOrPrice = listOfNotNull(
                formattedPrice.takeIf { it.isNotBlank() },
                property.street1,
                property.street2,
                property.zipCode,
                property.city,
                property.state,
                property.country,
            ).any { it.isNotBlank() }
            if (hasLocationOrPrice) {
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
                        Text(
                            text = stringResource(R.string.property_detail_location_price_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        DetailRow(stringResource(R.string.property_price), formattedPrice, tabular = true)
                        DetailRow(stringResource(R.string.property_street1), property.street1.orEmpty())
                        DetailRow(stringResource(R.string.property_street2), property.street2.orEmpty())
                        DetailRow(stringResource(R.string.property_zip), property.zipCode.orEmpty(), tabular = true)
                        DetailRow(stringResource(R.string.property_city), property.city.orEmpty())
                        DetailRow(stringResource(R.string.property_state), property.state.orEmpty())
                        DetailRow(stringResource(R.string.property_country), property.country.orEmpty())
                    }
                }
            }

            // Contact & Access Card
            val hasContact = !property.phone.isNullOrBlank() || !property.digicode.isNullOrBlank()
            if (hasContact) {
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
                        Text(
                            text = stringResource(R.string.property_detail_contact_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        DetailRow(
                            stringResource(R.string.property_phone),
                            property.phone.orEmpty(),
                            actions = phoneActions(property.phone.orEmpty()),
                            tabular = true,
                        )
                        DetailRow(
                            stringResource(R.string.property_digicode),
                            property.digicode.orEmpty(),
                            actions = copyActions(property.digicode.orEmpty()),
                        )
                    }
                }
            }

            if (state.canWrite) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onEdit(property) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.property_edit))
                    }
                    OutlinedButton(
                        onClick = { onDuplicate(property) },
                        enabled = !state.deleting,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.property_duplicate))
                    }
                    TextButton(
                        onClick = { onRequestDelete(property.localId) },
                        enabled = !state.deleting,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.property_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
    if (state.deleteCheckVisible && property != null) {
        DeleteCheckDialog(
            title = stringResource(R.string.property_delete),
            intro = stringResource(R.string.property_delete_confirm),
            confirmLabel = stringResource(R.string.property_confirm_delete),
            cancelLabel = stringResource(R.string.property_cancel),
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
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    actions: List<ContactAction> = emptyList(),
    tabular: Boolean = false,
) {
    if (value.isBlank()) return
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
        ContactActionsRow(actions = actions, value = value)
    }
}

@Composable
private fun PropertyField(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    error: String? = null,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = { focusManager.moveFocus(FocusDirection.Next) },
            onDone = { focusManager.clearFocus() },
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParentBuildingDropdown(
    buildings: List<Property>,
    selectedParentId: Int?,
    enabled: Boolean,
    onSelect: (Property?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = buildings.firstOrNull { it.serverId == selectedParentId }?.name
        ?: stringResource(R.string.property_parent_building_none)
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(stringResource(R.string.property_parent_building)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.property_parent_building_none)) },
                onClick = {
                    expanded = false
                    onSelect(null)
                },
            )
            buildings.forEach { building ->
                DropdownMenuItem(
                    text = { Text(building.name) },
                    onClick = {
                        expanded = false
                        onSelect(building)
                    },
                )
            }
        }
    }
}
