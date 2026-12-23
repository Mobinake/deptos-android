package com.deptos.android.feature.templates

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.messageText

@Composable
fun TemplatesScreen(viewModel: TemplatesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbar?.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    TemplatesContent(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onKindFilterChange = viewModel::onKindFilterChange,
        onRefresh = viewModel::refresh,
        onOpenCreateForm = viewModel::openCreateForm,
        onOpenEditForm = viewModel::openEditForm,
        onDelete = viewModel::delete,
        onClearError = viewModel::clearError,
        onFormChange = viewModel::onFormChange,
        onSubmit = viewModel::submit,
        onCloseForm = viewModel::closeForm,
    )
}

@Composable
internal fun TemplatesContent(
    state: TemplatesUiState,
    onQueryChange: (String) -> Unit,
    onKindFilterChange: (TemplateKind?) -> Unit,
    onRefresh: () -> Unit,
    onOpenCreateForm: () -> Unit,
    onOpenEditForm: (Template) -> Unit,
    onDelete: (Template) -> Unit,
    onClearError: () -> Unit,
    onFormChange: (TemplateForm) -> Unit,
    onSubmit: () -> Unit,
    onCloseForm: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.templates_search)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.refreshing,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.documents_refresh),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.kindFilter == null,
                    onClick = { onKindFilterChange(null) },
                    label = { Text(stringResource(R.string.documents_filter_all)) },
                )
                TemplateKind.entries.forEach { kind ->
                    FilterChip(
                        selected = state.kindFilter == kind,
                        onClick = { onKindFilterChange(kind) },
                        label = { Text(templateKindLabel(kind)) },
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
                    TextButton(onClick = onClearError) {
                        Text(stringResource(R.string.documents_dismiss))
                    }
                }
            }
            if (state.loading || state.refreshing) {
                val loadingDescription = stringResource(R.string.loading_content_description)
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(8.dp)
                        .semantics { contentDescription = loadingDescription },
                )
            }
            if (state.templates.isEmpty() && !state.loading) {
                EmptyStateCard(
                    title = stringResource(R.string.templates_empty_title),
                    description = stringResource(R.string.templates_empty),
                    iconRes = R.drawable.ic_contract,
                    actionLabel = if (state.canWrite) stringResource(R.string.templates_new) else null,
                    onAction = if (state.canWrite) onOpenCreateForm else null,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.templates, key = { it.id }) { template ->
                        TemplateCard(
                            template = template,
                            canWrite = state.canWrite,
                            onEdit = { onOpenEditForm(template) },
                            onDelete = { onDelete(template) },
                        )
                    }
                }
            }
        }
        if (state.canWrite) {
            FloatingActionButton(
                onClick = onOpenCreateForm,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.templates_new),
                )
            }
        }
    }

    if (state.formVisible) {
        TemplateFormDialog(
            state = state,
            onFormChange = onFormChange,
            onSubmit = onSubmit,
            onDismiss = onCloseForm,
        )
    }
}

@Composable
private fun templateKindLabel(kind: TemplateKind): String = stringResource(
    when (kind) {
        TemplateKind.TEXT -> R.string.templates_kind_text
        TemplateKind.FILE_DESCRIPTOR -> R.string.templates_kind_file_descriptor
    },
)

@Composable
private fun TemplateCard(
    template: Template,
    canWrite: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = template.name, fontWeight = FontWeight.SemiBold)
            Text(
                text = templateKindLabel(template.kind),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            template.description?.takeIf { it.isNotBlank() }?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall)
            }
            template.text?.takeIf { it.isNotBlank() }?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
            if (canWrite) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = onEdit) {
                        Text(stringResource(R.string.templates_edit))
                    }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(
                            text = stringResource(R.string.templates_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.templates_delete)) },
            text = { Text(stringResource(R.string.templates_delete_confirm)) },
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

@Composable
private fun TemplateFormDialog(
    state: TemplatesUiState,
    onFormChange: (TemplateForm) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val form = state.form
    val focusManager = LocalFocusManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (state.editingId == null) R.string.templates_create_title else R.string.templates_edit_title,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { onFormChange(form.copy(name = it)) },
                    label = { Text(stringResource(R.string.documents_name)) },
                    singleLine = true,
                    isError = state.nameError,
                    supportingText = if (state.nameError) {
                        { Text(stringResource(R.string.templates_error_name)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.description,
                    onValueChange = { onFormChange(form.copy(description = it)) },
                    label = { Text(stringResource(R.string.templates_description)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TemplateKind.entries.forEach { kind ->
                        FilterChip(
                            selected = form.kind == kind,
                            onClick = { onFormChange(form.copy(kind = kind)) },
                            label = { Text(templateKindLabel(kind)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = form.text,
                    onValueChange = { onFormChange(form.copy(text = it)) },
                    label = { Text(stringResource(R.string.templates_text)) },
                    minLines = 3,
                    isError = state.textError,
                    supportingText = if (state.textError) {
                        { Text(stringResource(R.string.templates_error_text)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth(),
                )
                state.error?.let { error ->
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSubmit, enabled = !state.saving) {
                Text(stringResource(R.string.documents_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.saving) {
                Text(stringResource(R.string.documents_dismiss))
            }
        },
    )
}
