package com.deptos.android.feature.documents

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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
import com.deptos.android.core.files.DocumentFiles
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.messageText

@Composable
fun DocumentsScreen(
    tenantServerId: Int? = null,
    tenantName: String? = null,
    viewModel: DocumentsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current

    LaunchedEffect(tenantServerId, tenantName) {
        viewModel.setTenant(tenantServerId, tenantName)
    }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbar?.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }
    val openFailed = stringResource(R.string.documents_open_failed)
    val shareFailed = stringResource(R.string.documents_share_failed)
    LaunchedEffect(state.pendingOpen, state.pendingShare) {
        state.pendingOpen?.let { file ->
            if (!DocumentFiles.open(context, file, DocumentFiles.mimeTypeFor(file.name))) {
                snackbar?.showSnackbar(openFailed)
            }
            viewModel.consumePendingFile()
        }
        state.pendingShare?.let { file ->
            if (!DocumentFiles.share(context, file, DocumentFiles.mimeTypeFor(file.name))) {
                snackbar?.showSnackbar(shareFailed)
            }
            viewModel.consumePendingFile()
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let {
            val display = DocumentFiles.displayName(context, it, "imagen.jpg")
            val name = if (DocumentFiles.extensionOf(display).isBlank()) "$display.jpg" else display
            viewModel.onFilePicked(it, name)
        }
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val display = DocumentFiles.displayName(context, it, "documento")
            viewModel.onFilePicked(it, display)
        }
    }

    val titleTenant = state.tenantName
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (titleTenant != null) {
                Text(
                    text = stringResource(R.string.documents_title_tenant, titleTenant),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    label = { Text(stringResource(R.string.documents_search)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = viewModel::refresh,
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
                    onClick = { viewModel.onKindFilterChange(null) },
                    label = { Text(stringResource(R.string.documents_filter_all)) },
                )
                DocumentKind.entries.forEach { kind ->
                    FilterChip(
                        selected = state.kindFilter == kind,
                        onClick = { viewModel.onKindFilterChange(kind) },
                        label = { Text(kindLabel(kind)) },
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
            if (state.documents.isEmpty() && !state.loading) {
                EmptyStateCard(
                    title = stringResource(R.string.documents_empty_title),
                    description = stringResource(R.string.documents_empty),
                    iconRes = R.drawable.ic_contract,
                    actionLabel = if (state.canWrite) stringResource(R.string.documents_new) else null,
                    onAction = if (state.canWrite) viewModel::openCreateForm else null,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.documents, key = { it.id }) { document ->
                        DocumentCard(
                            document = document,
                            canWrite = state.canWrite,
                            onOpen = { viewModel.openDocument(document) },
                            onShare = { viewModel.shareDocument(document) },
                            onEmail = { viewModel.openEmailDialog(document) },
                            onDelete = { viewModel.delete(document) },
                        )
                    }
                }
            }
        }
        if (state.canWrite) {
            FloatingActionButton(
                onClick = viewModel::openCreateForm,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.documents_new),
                )
            }
        }
    }

    if (state.createVisible) {
        CreateDocumentDialog(
            state = state,
            onFormChange = viewModel::onFormChange,
            onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPickFile = {
                openDocument.launch(
                    arrayOf(
                        "application/pdf",
                        "image/png",
                        "image/jpeg",
                        "image/webp",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    ),
                )
            },
            onSubmit = viewModel::submit,
            onDismiss = viewModel::closeCreateForm,
        )
    }

    if (state.emailVisible) {
        DocumentEmailDialog(
            state = state,
            onFormChange = viewModel::onEmailFormChange,
            onSubmit = viewModel::submitEmail,
            onDismiss = viewModel::closeEmailDialog,
        )
    }
}

@Composable
private fun kindLabel(kind: DocumentKind): String = stringResource(
    when (kind) {
        DocumentKind.TEXT -> R.string.documents_kind_text
        DocumentKind.FILE -> R.string.documents_kind_file
    },
)

@Composable
private fun DocumentCard(
    document: Document,
    canWrite: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onEmail: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val expiryText = document.expiryDate
        ?.takeIf { it.isNotBlank() }
        ?.let { stringResource(R.string.documents_expiry_short, formatDisplayDate(it)) }
    val metaText = listOfNotNull(
        kindLabel(document.kind),
        expiryText,
        document.fileSize?.let { "$it bytes" },
    ).joinToString(" · ")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = document.name, fontWeight = FontWeight.SemiBold)
            Text(
                text = metaText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            document.text?.takeIf { it.isNotBlank() }?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (document.kind == DocumentKind.FILE) {
                    TextButton(onClick = onOpen) {
                        Text(stringResource(R.string.documents_open))
                    }
                    TextButton(onClick = onShare) {
                        Text(stringResource(R.string.documents_share))
                    }
                }
                if (canWrite) {
                    TextButton(onClick = onEmail) {
                        Text(stringResource(R.string.documents_send_email))
                    }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text(
                            text = stringResource(R.string.documents_delete),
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
            title = { Text(stringResource(R.string.documents_delete)) },
            text = { Text(stringResource(R.string.documents_delete_confirm)) },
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
private fun CreateDocumentDialog(
    state: DocumentsUiState,
    onFormChange: (DocumentForm) -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val form = state.form
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.documents_create_title)) },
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DocumentKind.entries.forEach { kind ->
                        FilterChip(
                            selected = form.kind == kind,
                            onClick = { onFormChange(form.copy(kind = kind)) },
                            label = { Text(kindLabel(kind)) },
                        )
                    }
                }
                if (form.kind == DocumentKind.TEXT) {
                    OutlinedTextField(
                        value = form.text,
                        onValueChange = { onFormChange(form.copy(text = it)) },
                        label = { Text(stringResource(R.string.documents_text_label)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = form.pickedUriName ?: stringResource(R.string.documents_no_file),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = onPickImage) {
                            Text(stringResource(R.string.documents_pick_image))
                        }
                        OutlinedButton(onClick = onPickFile) {
                            Text(stringResource(R.string.documents_pick_file))
                        }
                    }
                }
                OutlinedTextField(
                    value = form.expiryDate,
                    onValueChange = { onFormChange(form.copy(expiryDate = it)) },
                    label = { Text(stringResource(R.string.documents_expiry)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                state.error?.let { error ->
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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

@Composable
private fun DocumentEmailDialog(
    state: DocumentsUiState,
    onFormChange: (DocumentEmailForm) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val form = state.emailForm
    val focusManager = LocalFocusManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.documents_email_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = form.toEmail,
                    onValueChange = { onFormChange(form.copy(toEmail = it)) },
                    label = { Text(stringResource(R.string.emails_to)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.subject,
                    onValueChange = { onFormChange(form.copy(subject = it)) },
                    label = { Text(stringResource(R.string.emails_subject)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.body,
                    onValueChange = { onFormChange(form.copy(body = it)) },
                    label = { Text(stringResource(R.string.emails_body)) },
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = form.kind == EmailKind.RENT_NOTICE,
                        onClick = { onFormChange(form.copy(kind = EmailKind.RENT_NOTICE)) },
                        label = { Text(stringResource(R.string.emails_kind_rent_notice)) },
                    )
                    FilterChip(
                        selected = form.kind == EmailKind.RECEIPT,
                        onClick = { onFormChange(form.copy(kind = EmailKind.RECEIPT)) },
                        label = { Text(stringResource(R.string.emails_kind_receipt)) },
                    )
                }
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
            TextButton(onClick = onSubmit, enabled = !state.emailSending) {
                Text(stringResource(R.string.emails_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.emailSending) {
                Text(stringResource(R.string.documents_dismiss))
            }
        },
    )
}
