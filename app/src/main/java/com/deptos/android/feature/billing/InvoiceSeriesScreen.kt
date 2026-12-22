package com.deptos.android.feature.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.messageText

@Composable
fun InvoiceSeriesScreen(viewModel: InvoiceSeriesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current
    val scrollState = rememberScrollState()
    val created = stringResource(R.string.invoice_series_created)
    val updated = stringResource(R.string.invoice_series_updated)
    val deleted = stringResource(R.string.invoice_series_deleted)
    LaunchedEffect(state.formVisible, state.canManage) {
        if (state.formVisible && state.canManage) {
            scrollState.animateScrollTo(0)
        }
    }
    LaunchedEffect(state.message) {
        val text = when (state.message) {
            BillingMessage.CREATED -> created
            BillingMessage.UPDATED -> updated
            BillingMessage.DELETED -> deleted
            null -> null
        }
        if (text != null) {
            snackbar?.showSnackbar(text)
            viewModel.consumeMessage()
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .imePadding()
                .padding(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = if (state.canManage && !state.formVisible) 88.dp else 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = viewModel::refresh,
                    enabled = !state.refreshing,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.invoice_series_refresh),
                    )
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
                    TextButton(onClick = viewModel::clearError) {
                        Text(stringResource(R.string.rent_cancel))
                    }
                }
            }
            if (state.formVisible && state.canManage) {
                InvoiceSeriesForm(state = state, viewModel = viewModel)
            }
            if (state.loading) {
                val loadingDescription = stringResource(R.string.loading_content_description)
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics { contentDescription = loadingDescription },
                )
            } else if (state.series.isEmpty()) {
                EmptyStateCard(
                    title = stringResource(R.string.invoice_series_empty_title),
                    description = stringResource(R.string.invoice_series_empty),
                    iconRes = R.drawable.ic_contract,
                    actionLabel = if (state.canManage && !state.formVisible) {
                        stringResource(R.string.invoice_series_add)
                    } else {
                        null
                    },
                    onAction = if (state.canManage && !state.formVisible) viewModel::openForm else null,
                )
            } else {
                state.series.forEach { series ->
                    InvoiceSeriesCard(
                        series = series,
                        enabled = state.canManage && state.busyId != series.id,
                        onToggle = { viewModel.toggleActive(series) },
                        onDelete = { viewModel.delete(series) },
                    )
                }
            }
        }
        if (state.canManage && !state.formVisible) {
            FloatingActionButton(
                onClick = viewModel::openForm,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.invoice_series_add),
                )
            }
        }
    }
}

@Composable
private fun InvoiceSeriesForm(
    state: InvoiceSeriesUiState,
    viewModel: InvoiceSeriesViewModel,
) {
    val enabled = !state.saving
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::onNameChange,
                label = { Text(stringResource(R.string.invoice_series_name)) },
                enabled = enabled,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.prefix,
                onValueChange = viewModel::onPrefixChange,
                label = { Text(stringResource(R.string.invoice_series_prefix)) },
                enabled = enabled,
                singleLine = true,
                isError = state.prefixError,
                supportingText = if (state.prefixError) {
                    { Text(stringResource(R.string.invoice_series_prefix_required)) }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.initialNumber,
                onValueChange = viewModel::onInitialNumberChange,
                label = { Text(stringResource(R.string.invoice_series_initial_number)) },
                enabled = enabled,
                singleLine = true,
                isError = state.initialNumberError,
                supportingText = if (state.initialNumberError) {
                    { Text(stringResource(R.string.invoice_series_initial_error)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.timbrado,
                onValueChange = viewModel::onTimbradoChange,
                label = { Text(stringResource(R.string.invoice_series_timbrado)) },
                enabled = enabled,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.validFrom,
                onValueChange = viewModel::onValidFromChange,
                label = { Text(stringResource(R.string.invoice_series_valid_from)) },
                enabled = enabled,
                singleLine = true,
                isError = state.datesError,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.validUntil,
                onValueChange = viewModel::onValidUntilChange,
                label = { Text(stringResource(R.string.invoice_series_valid_until)) },
                enabled = enabled,
                singleLine = true,
                isError = state.datesError || state.rangeError,
                supportingText = when {
                    state.datesError -> {
                        { Text(stringResource(R.string.invoice_series_dates_error)) }
                    }
                    state.rangeError -> {
                        { Text(stringResource(R.string.invoice_series_range_error)) }
                    }
                    else -> null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            FilterChip(
                selected = state.active,
                onClick = { if (enabled) viewModel.onActiveChange(!state.active) },
                enabled = enabled,
                label = {
                    Text(
                        stringResource(
                            if (state.active) R.string.invoice_series_active else R.string.invoice_series_inactive,
                        ),
                    )
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = viewModel::submit,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.invoice_series_save))
                }
                OutlinedButton(
                    onClick = viewModel::closeForm,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.rent_cancel))
                }
            }
        }
    }
}

@Composable
internal fun InvoiceSeriesCard(
    series: ReceiptSeries,
    enabled: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by rememberSaveable(series.id) { mutableStateOf(false) }
    val displayName = series.name?.takeIf { it.isNotBlank() } ?: series.prefix
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = buildList {
                    add(series.prefix)
                    add(stringResource(R.string.invoice_series_next_number, series.nextNumber))
                    series.timbrado?.takeIf { it.isNotBlank() }?.let { add(it) }
                    add(
                        stringResource(
                            if (series.active) R.string.invoice_series_active else R.string.invoice_series_inactive,
                        ),
                    )
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val from = series.validFrom.orEmpty().let(::formatDisplayDate)
            val until = series.validUntil.orEmpty().let(::formatDisplayDate)
            if (from.isNotBlank() || until.isNotBlank()) {
                Text(
                    text = "$from – $until",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onToggle,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (series.active) R.string.invoice_series_deactivate else R.string.invoice_series_activate,
                        ),
                    )
                }
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.invoice_series_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.invoice_series_delete)) },
            text = { Text(stringResource(R.string.invoice_series_delete_confirm, displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) {
                    Text(stringResource(R.string.documents_delete_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.documents_dismiss))
                }
            },
        )
    }
}
