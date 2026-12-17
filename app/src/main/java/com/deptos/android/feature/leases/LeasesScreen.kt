package com.deptos.android.feature.leases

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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText

@Composable
fun LeasesScreen(viewModel: LeasesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.formVisible) {
        BackHandler(enabled = true) { viewModel.closeForm() }
        LeaseFormScreen(
            state = state,
            onFormChange = viewModel::onFormChange,
            onSubmit = viewModel::submit,
            onBack = viewModel::closeForm,
            onDelete = viewModel::deleteLease,
        )
    } else {
        LeaseListScreen(
            state = state,
            onActiveOnlyChange = viewModel::onActiveOnlyChange,
            onCreate = viewModel::openCreateForm,
            onOpen = viewModel::openEditForm,
            onRetry = viewModel::retryConflict,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeaseListScreen(
    state: LeasesUiState,
    onActiveOnlyChange: (Boolean) -> Unit,
    onCreate: () -> Unit,
    onOpen: (Lease) -> Unit,
    onRetry: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = state.activeOnly,
            onClick = { onActiveOnlyChange(!state.activeOnly) },
            label = { Text(stringResource(R.string.leases_active_only)) },
        )
        if (state.canWrite) {
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.lease_new))
            }
        }
        state.error?.let { error ->
            Text(
                text = error.messageText(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else if (state.leases.isEmpty()) {
            Text(
                text = stringResource(R.string.leases_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.leases, key = { it.localId }) { lease ->
                    LeaseCard(
                        lease = lease,
                        canWrite = state.canWrite,
                        onClick = { onOpen(lease) },
                        onRetry = { onRetry(lease.localId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LeaseCard(
    lease: Lease,
    canWrite: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = lease.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (!lease.description.isNullOrBlank()) {
                Text(
                    text = lease.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(
                    R.string.lease_terms_summary,
                    lease.numberOfTerms,
                    lease.timeRange.label(),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = buildString {
                    append(
                        stringResource(
                            if (lease.active) R.string.lease_active_label else R.string.lease_inactive_label,
                        ),
                    )
                    if (lease.autoRenew) {
                        append(" · ")
                        append(stringResource(R.string.lease_auto_renew_label))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (lease.syncStatus != SyncStatus.SYNCED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SyncStatusBadge(lease.syncStatus)
                    if (lease.syncStatus == SyncStatus.FAILED_CONFLICT && canWrite) {
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.sync_retry)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeaseFormScreen(
    state: LeasesUiState,
    onFormChange: (LeaseForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving && !state.deleting
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !state.saving && !state.deleting) { Text(stringResource(R.string.lease_back)) }
            Text(
                text = stringResource(
                    if (state.editingLocalId == null) R.string.lease_new else R.string.lease_edit,
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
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
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.description,
            onValueChange = { onFormChange(form.copy(description = it)) },
            label = { Text(stringResource(R.string.lease_description)) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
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
        Row(
            modifier = Modifier.toggleable(
                value = form.active,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onFormChange(form.copy(active = it)) },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = form.active,
                onCheckedChange = null,
                enabled = enabled,
            )
            Text(stringResource(R.string.lease_active))
        }
        Row(
            modifier = Modifier.toggleable(
                value = form.autoRenew,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onFormChange(form.copy(autoRenew = it)) },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = form.autoRenew,
                onCheckedChange = null,
                enabled = enabled,
            )
            Text(stringResource(R.string.lease_auto_renew))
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (state.saving) R.string.lease_saving else R.string.lease_save,
                    ),
                )
            }
        }
        if (state.editingLocalId != null && state.canWrite) {
            TextButton(
                onClick = { confirmDelete = true },
                enabled = !state.deleting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.lease_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (confirmDelete && state.editingLocalId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.lease_delete)) },
            text = { Text(stringResource(R.string.lease_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        state.editingLocalId?.let(onDelete)
                    },
                ) {
                    Text(stringResource(R.string.lease_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.lease_cancel))
                }
            },
        )
    }
}
