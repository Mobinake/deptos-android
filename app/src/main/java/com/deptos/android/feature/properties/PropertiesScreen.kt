package com.deptos.android.feature.properties

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText

@Composable
fun PropertiesScreen(viewModel: PropertiesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    when {
        state.formVisible -> {
            BackHandler(enabled = true) { viewModel.closeForm() }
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
                onDelete = viewModel::deleteProperty,
                onRetry = viewModel::retryConflict,
                onClearError = viewModel::clearError,
            )
        }
        else -> PropertyListScreen(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onKindChange = viewModel::onKindFilterChange,
            onCreate = viewModel::openCreateForm,
            onOpen = viewModel::openDetail,
            onRetry = viewModel::retryConflict,
            onClearError = viewModel::clearError,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PropertyListScreen(
    state: PropertiesUiState,
    onQueryChange: (String) -> Unit,
    onKindChange: (PropertyKind?) -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: (String) -> Unit,
    onClearError: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(R.string.properties_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
        if (state.canWrite) {
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.property_new))
            }
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = onClearError) { Text(stringResource(R.string.property_cancel)) }
            }
        }
        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else if (state.properties.isEmpty()) {
            Text(
                text = stringResource(R.string.properties_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.properties, key = { it.localId }) { property ->
                    PropertyCard(
                        property = property,
                        canWrite = state.canWrite,
                        onClick = { onOpen(property.localId) },
                        onRetry = { onRetry(property.localId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PropertyCard(
    property: Property,
    canWrite: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = property.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val subtitle = listOfNotNull(
                property.type.label(),
                property.city?.trim()?.takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val priceText = property.price?.let { "$it" } ?: "—"
            Text(
                text = "$priceText · ${propertyStatusLabel(property.status)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (property.syncStatus != SyncStatus.SYNCED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SyncStatusBadge(property.syncStatus)
                    if (property.syncStatus == SyncStatus.FAILED_CONFLICT && canWrite) {
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.sync_retry)) }
                    }
                }
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PropertyFormScreen(
    state: PropertiesUiState,
    onFormChange: (PropertyForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !state.saving) { Text(stringResource(R.string.property_back)) }
            Text(
                text = stringResource(
                    if (state.editingLocalId == null) R.string.property_new else R.string.property_edit,
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        PropertyField(
            value = form.name,
            label = stringResource(R.string.property_name),
            enabled = enabled,
            error = if (state.nameError) stringResource(R.string.property_error_name) else null,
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
                    onClick = { onFormChange(form.copy(kind = kind.wire)) },
                    label = { Text(kind.label()) },
                    enabled = enabled,
                )
            }
        }
        PropertyField(
            value = form.description,
            label = stringResource(R.string.property_description),
            enabled = enabled,
            onChange = { onFormChange(form.copy(description = it)) },
        )
        PropertyField(
            value = form.surface,
            label = stringResource(R.string.property_surface),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.surfaceError) stringResource(R.string.property_error_surface) else null,
            onChange = { onFormChange(form.copy(surface = it)) },
        )
        PropertyField(
            value = form.price,
            label = stringResource(R.string.property_price),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.priceError) stringResource(R.string.property_error_price) else null,
            onChange = { onFormChange(form.copy(price = it)) },
        )
        PropertyField(
            value = form.phone,
            label = stringResource(R.string.property_phone),
            enabled = enabled,
            keyboardType = KeyboardType.Phone,
            onChange = { onFormChange(form.copy(phone = it)) },
        )
        PropertyField(
            value = form.digicode,
            label = stringResource(R.string.property_digicode),
            enabled = enabled,
            onChange = { onFormChange(form.copy(digicode = it)) },
        )
        PropertyField(
            value = form.street1,
            label = stringResource(R.string.property_street1),
            enabled = enabled,
            onChange = { onFormChange(form.copy(street1 = it)) },
        )
        PropertyField(
            value = form.street2,
            label = stringResource(R.string.property_street2),
            enabled = enabled,
            onChange = { onFormChange(form.copy(street2 = it)) },
        )
        PropertyField(
            value = form.zipCode,
            label = stringResource(R.string.property_zip),
            enabled = enabled,
            onChange = { onFormChange(form.copy(zipCode = it)) },
        )
        PropertyField(
            value = form.city,
            label = stringResource(R.string.property_city),
            enabled = enabled,
            onChange = { onFormChange(form.copy(city = it)) },
        )
        PropertyField(
            value = form.state,
            label = stringResource(R.string.property_state),
            enabled = enabled,
            onChange = { onFormChange(form.copy(state = it)) },
        )
        PropertyField(
            value = form.country,
            label = stringResource(R.string.property_country),
            enabled = enabled,
            onChange = { onFormChange(form.copy(country = it)) },
        )
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearError) { Text(stringResource(R.string.property_cancel)) }
            }
        }
        if (state.canWrite) {
            Button(
                onClick = onSubmit,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (state.saving) R.string.property_saving else R.string.property_save,
                    ),
                )
            }
        }
    }
}

@Composable
private fun PropertyDetailScreen(
    state: PropertiesUiState,
    onBack: () -> Unit,
    onEdit: (Property) -> Unit,
    onDelete: (String) -> Unit,
    onRetry: (String) -> Unit,
    onClearError: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val property = state.detail
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !state.deleting) { Text(stringResource(R.string.property_back)) }
            Text(
                text = stringResource(R.string.property_detail),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearError) { Text(stringResource(R.string.property_cancel)) }
            }
        }
        if (property == null) {
            Text(
                text = stringResource(R.string.property_not_found),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(text = property.name, style = MaterialTheme.typography.headlineSmall)
            DetailRow(stringResource(R.string.property_kind), property.type.label())
            DetailRow(stringResource(R.string.property_description), property.description.orEmpty())
            DetailRow(stringResource(R.string.property_surface), property.surface.orEmpty())
            DetailRow(stringResource(R.string.property_price), property.price.orEmpty())
            DetailRow(stringResource(R.string.property_phone), property.phone.orEmpty())
            DetailRow(stringResource(R.string.property_digicode), property.digicode.orEmpty())
            DetailRow(stringResource(R.string.property_street1), property.street1.orEmpty())
            DetailRow(stringResource(R.string.property_street2), property.street2.orEmpty())
            DetailRow(stringResource(R.string.property_zip), property.zipCode.orEmpty())
            DetailRow(stringResource(R.string.property_city), property.city.orEmpty())
            DetailRow(stringResource(R.string.property_state), property.state.orEmpty())
            DetailRow(stringResource(R.string.property_country), property.country.orEmpty())
            DetailRow(
                stringResource(R.string.property_status),
                propertyStatusLabel(property.status),
            )
            SyncStatusBadge(property.syncStatus)
            if (property.syncStatus == SyncStatus.FAILED_CONFLICT && state.canWrite) {
                Button(onClick = { onRetry(property.localId) }) {
                    Text(stringResource(R.string.sync_retry))
                }
            }
            if (state.canWrite) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onEdit(property) }) {
                        Text(stringResource(R.string.property_edit))
                    }
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = !state.deleting,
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
    if (confirmDelete && property != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.property_delete)) },
            text = { Text(stringResource(R.string.property_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete(property.localId)
                    },
                ) {
                    Text(stringResource(R.string.property_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.property_cancel))
                }
            },
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PropertyField(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    error: String? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}
