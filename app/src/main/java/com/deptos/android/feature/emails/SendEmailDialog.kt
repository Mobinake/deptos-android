package com.deptos.android.feature.emails

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.Template

@Composable
fun SendEmailDialog(
    toEmail: String,
    subject: String,
    body: String,
    kind: EmailKind,
    templates: List<Template>,
    documents: List<Document>,
    selectedTemplateId: Int?,
    selectedDocumentId: Int?,
    sending: Boolean,
    error: String?,
    onToChange: (String) -> Unit,
    onSubjectChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onKindChange: (EmailKind) -> Unit,
    onTemplateSelect: (Int?) -> Unit,
    onDocumentSelect: (Int?) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.emails_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = toEmail,
                    onValueChange = onToChange,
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
                    value = subject,
                    onValueChange = onSubjectChange,
                    label = { Text(stringResource(R.string.emails_subject)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = onBodyChange,
                    label = { Text(stringResource(R.string.emails_body)) },
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kind == EmailKind.RENT_NOTICE,
                        onClick = { onKindChange(EmailKind.RENT_NOTICE) },
                        label = { Text(stringResource(R.string.emails_kind_rent_notice)) },
                    )
                    FilterChip(
                        selected = kind == EmailKind.RECEIPT,
                        onClick = { onKindChange(EmailKind.RECEIPT) },
                        label = { Text(stringResource(R.string.emails_kind_receipt)) },
                    )
                }
                if (templates.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.emails_attach_template),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedTemplateId == null,
                            onClick = { onTemplateSelect(null) },
                            label = { Text(stringResource(R.string.emails_attach_none)) },
                        )
                        templates.forEach { template ->
                            FilterChip(
                                selected = selectedTemplateId == template.id,
                                onClick = { onTemplateSelect(template.id) },
                                label = { Text(template.name) },
                            )
                        }
                    }
                }
                if (documents.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.emails_attach_document),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedDocumentId == null,
                            onClick = { onDocumentSelect(null) },
                            label = { Text(stringResource(R.string.emails_attach_none)) },
                        )
                        documents.forEach { document ->
                            FilterChip(
                                selected = selectedDocumentId == document.id,
                                onClick = { onDocumentSelect(document.id) },
                                label = { Text(document.name) },
                            )
                        }
                    }
                }
                error?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSubmit, enabled = !sending) {
                Text(stringResource(R.string.emails_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !sending) {
                Text(stringResource(R.string.documents_dismiss))
            }
        },
    )
}
