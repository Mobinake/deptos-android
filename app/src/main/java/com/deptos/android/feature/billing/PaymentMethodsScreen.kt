package com.deptos.android.feature.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.messageText

@Composable
fun PaymentMethodsScreen(viewModel: PaymentMethodsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current
    val created = stringResource(R.string.payment_methods_created)
    val updated = stringResource(R.string.payment_methods_updated)
    val deleted = stringResource(R.string.payment_methods_deleted)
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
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
                    contentDescription = stringResource(R.string.payment_methods_refresh),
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
        if (state.canManage) {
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
                        label = { Text(stringResource(R.string.payment_methods_name)) },
                        enabled = !state.saving,
                        singleLine = true,
                        isError = state.nameError,
                        supportingText = if (state.nameError) {
                            { Text(stringResource(R.string.payment_methods_name_required)) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.code,
                        onValueChange = viewModel::onCodeChange,
                        label = { Text(stringResource(R.string.payment_methods_code)) },
                        enabled = !state.saving,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = viewModel::create,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.payment_methods_add))
                    }
                }
            }
        }
        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else if (state.methods.isEmpty()) {
            EmptyStateCard(
                title = stringResource(R.string.payment_methods_empty_title),
                description = stringResource(R.string.payment_methods_empty),
                iconRes = R.drawable.ic_payments,
            )
        } else {
            state.methods.forEach { method ->
                PaymentMethodCard(
                    method = method,
                    enabled = state.canManage && state.busyId != method.id,
                    onToggle = { viewModel.toggleActive(method) },
                    onDelete = { viewModel.delete(method) },
                )
            }
        }
    }
}

@Composable
internal fun PaymentMethodCard(
    method: PaymentMethod,
    enabled: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by rememberSaveable(method.id) { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = method.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val tags = buildList {
                if (method.code.isNotBlank()) add(method.code)
                if (method.isStandard) add(stringResource(R.string.payment_methods_standard))
                add(
                    stringResource(
                        if (method.active) R.string.payment_methods_active else R.string.payment_methods_inactive,
                    ),
                )
            }
            Text(
                text = tags.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                            if (method.active) R.string.payment_methods_deactivate else R.string.payment_methods_activate,
                        ),
                    )
                }
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.payment_methods_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.payment_methods_delete)) },
            text = { Text(stringResource(R.string.payment_methods_delete_confirm, method.name)) },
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
