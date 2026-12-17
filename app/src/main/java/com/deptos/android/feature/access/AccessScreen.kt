package com.deptos.android.feature.access

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.ui.PasswordField
import com.deptos.android.ui.messageText

@Composable
fun AccessScreen(viewModel: AccessViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AccessContent(
        state = state,
        onEmailChange = viewModel::onEmailChange,
        onFirstnameChange = viewModel::onFirstnameChange,
        onLastnameChange = viewModel::onLastnameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onAdd = viewModel::addMember,
        onRequestRemove = viewModel::requestRemoveMember,
        onConfirmRemove = viewModel::confirmRemoveMember,
        onCancelRemove = viewModel::cancelRemoveMember,
        onRetry = viewModel::load,
    )
}

@Composable
fun AccessContent(
    state: AccessUiState,
    onEmailChange: (String) -> Unit,
    onFirstnameChange: (String) -> Unit,
    onLastnameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onAdd: () -> Unit,
    onRequestRemove: (Int) -> Unit,
    onConfirmRemove: () -> Unit,
    onCancelRemove: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.members_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.members_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.added) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Text(
                    text = stringResource(R.string.members_added),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier.semantics { contentDescription = loadingDescription },
            )
        }

        state.error?.let { error ->
            Text(
                text = error.messageText(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextButton(onClick = onRetry, enabled = !state.loading) {
                Text(stringResource(R.string.sync_retry))
            }
        }

        state.members.forEach { member ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = member.fullName,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = member.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            if (member.role == RealmRole.OWNER) R.string.members_owner else R.string.members_collaborator,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (state.canManage && member.role != RealmRole.OWNER) {
                    TextButton(
                        onClick = { onRequestRemove(member.id) },
                        enabled = state.removingId == null,
                    ) {
                        Text(stringResource(R.string.members_remove))
                    }
                }
            }
            HorizontalDivider()
        }

        if (state.members.none { it.role == RealmRole.COLLABORATOR }) {
            Text(
                text = stringResource(R.string.members_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.removed) {
            Text(text = stringResource(R.string.members_removed), color = MaterialTheme.colorScheme.primary)
        }

        if (!state.canManage) {
            Text(
                text = stringResource(R.string.placeholder_forbidden),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            return@Column
        }

        Text(
            text = stringResource(R.string.members_add),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            value = state.firstname,
            onValueChange = onFirstnameChange,
            label = { Text(stringResource(R.string.signup_firstname)) },
            enabled = !state.adding,
            singleLine = true,
            isError = state.addMissingFields && state.firstname.isBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.lastname,
            onValueChange = onLastnameChange,
            label = { Text(stringResource(R.string.signup_lastname)) },
            enabled = !state.adding,
            singleLine = true,
            isError = state.addMissingFields && state.lastname.isBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.email,
            onValueChange = onEmailChange,
            label = { Text(stringResource(R.string.login_email)) },
            enabled = !state.adding,
            singleLine = true,
            isError = state.addMissingFields && state.email.isBlank(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(
            value = state.password,
            onValueChange = onPasswordChange,
            label = stringResource(R.string.login_password),
            enabled = !state.adding,
            isError = state.addMissingFields && state.password.isBlank(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        state.addError?.let { error ->
            Text(
                text = error.messageText(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(onClick = onAdd, enabled = !state.adding, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.members_add_submit))
        }
    }
    if (state.pendingRemoveId != null) {
        val pendingMember = state.members.firstOrNull { it.id == state.pendingRemoveId }
        val pendingName = pendingMember?.fullName?.takeIf { it.isNotBlank() } ?: pendingMember?.email.orEmpty()
        AlertDialog(
            onDismissRequest = onCancelRemove,
            title = { Text(stringResource(R.string.members_remove_confirm_title)) },
            text = {
                Text(
                    if (pendingName.isNotBlank()) {
                        stringResource(R.string.members_remove_confirm, pendingName)
                    } else {
                        stringResource(R.string.members_remove_confirm_generic)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmRemove) {
                    Text(stringResource(R.string.members_remove_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelRemove) {
                    Text(stringResource(R.string.members_remove_cancel))
                }
            },
        )
    }
}
