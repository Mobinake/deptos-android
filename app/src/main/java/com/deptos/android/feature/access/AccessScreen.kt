package com.deptos.android.feature.access

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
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
        onConsumeAdded = viewModel::consumeAdded,
        onConsumeRemoved = viewModel::consumeRemoved,
        onShowInactiveChange = viewModel::onShowInactiveChange,
        onRequestEdit = viewModel::requestEditMember,
        onEditFirstnameChange = viewModel::onEditFirstnameChange,
        onEditLastnameChange = viewModel::onEditLastnameChange,
        onEditEmailChange = viewModel::onEditEmailChange,
        onConfirmEdit = viewModel::confirmEditMember,
        onCancelEdit = viewModel::cancelEditMember,
        onRequestResetPass = viewModel::requestResetMemberPassword,
        onResetPassChange = viewModel::onResetPassChange,
        onResetConfirmChange = viewModel::onResetConfirmChange,
        onConfirmResetPass = viewModel::confirmResetMemberPassword,
        onCancelResetPass = viewModel::cancelResetMemberPassword,
        onRequestToggle = viewModel::requestToggleMember,
        onConfirmToggle = viewModel::confirmToggleMember,
        onCancelToggle = viewModel::cancelToggleMember,
        onConsumeUpdated = viewModel::consumeUpdated,
        onConsumeResetDone = viewModel::consumeResetDone,
        onConsumeActivated = viewModel::consumeActivated,
        onConsumeDeactivated = viewModel::consumeDeactivated,
    )
}

@OptIn(ExperimentalLayoutApi::class)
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
    onConsumeAdded: () -> Unit = {},
    onConsumeRemoved: () -> Unit = {},
    onShowInactiveChange: (Boolean) -> Unit = {},
    onRequestEdit: (Int) -> Unit = {},
    onEditFirstnameChange: (String) -> Unit = {},
    onEditLastnameChange: (String) -> Unit = {},
    onEditEmailChange: (String) -> Unit = {},
    onConfirmEdit: () -> Unit = {},
    onCancelEdit: () -> Unit = {},
    onRequestResetPass: (Int) -> Unit = {},
    onResetPassChange: (String) -> Unit = {},
    onResetConfirmChange: (String) -> Unit = {},
    onConfirmResetPass: () -> Unit = {},
    onCancelResetPass: () -> Unit = {},
    onRequestToggle: (Int) -> Unit = {},
    onConfirmToggle: () -> Unit = {},
    onCancelToggle: () -> Unit = {},
    onConsumeUpdated: () -> Unit = {},
    onConsumeResetDone: () -> Unit = {},
    onConsumeActivated: () -> Unit = {},
    onConsumeDeactivated: () -> Unit = {},
) {
    val snackbar = LocalAppSnackbar.current
    val addedMessage = stringResource(R.string.members_added)
    val removedMessage = stringResource(R.string.members_removed)
    val updatedMessage = stringResource(R.string.members_updated)
    val resetDoneMessage = stringResource(R.string.members_reset_pass_done)
    val activatedMessage = stringResource(R.string.members_activated)
    val deactivatedMessage = stringResource(R.string.members_deactivated)
    LaunchedEffect(state.added) {
        if (state.added) {
            snackbar?.showSnackbar(addedMessage)
            onConsumeAdded()
        }
    }
    LaunchedEffect(state.removed) {
        if (state.removed) {
            snackbar?.showSnackbar(removedMessage)
            onConsumeRemoved()
        }
    }
    LaunchedEffect(state.updated) {
        if (state.updated) {
            snackbar?.showSnackbar(updatedMessage)
            onConsumeUpdated()
        }
    }
    LaunchedEffect(state.resetDone) {
        if (state.resetDone) {
            snackbar?.showSnackbar(resetDoneMessage)
            onConsumeResetDone()
        }
    }
    LaunchedEffect(state.activated) {
        if (state.activated) {
            snackbar?.showSnackbar(activatedMessage)
            onConsumeActivated()
        }
    }
    LaunchedEffect(state.deactivated) {
        if (state.deactivated) {
            snackbar?.showSnackbar(deactivatedMessage)
            onConsumeDeactivated()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.members_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FilterChip(
            selected = state.showInactive,
            onClick = { onShowInactiveChange(!state.showInactive) },
            label = { Text(stringResource(R.string.members_show_inactive)) },
            enabled = !state.loading,
        )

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

        val actionsEnabled = !state.editing &&
            !state.resetting &&
            state.removingId == null &&
            state.togglingId == null
        state.members.forEach { member ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = member.fullName,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = member.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(
                                        if (member.role == RealmRole.OWNER) {
                                            R.string.members_owner
                                        } else {
                                            R.string.members_collaborator
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (!member.isActive) {
                                    Text(
                                        text = stringResource(R.string.members_inactive),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    if (state.canManage && member.role != RealmRole.OWNER) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { onRequestEdit(member.id) },
                                enabled = actionsEnabled,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.members_edit))
                            }
                            TextButton(
                                onClick = { onRequestResetPass(member.id) },
                                enabled = actionsEnabled,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.members_reset_pass))
                            }
                            TextButton(
                                onClick = { onRequestToggle(member.id) },
                                enabled = actionsEnabled,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    stringResource(
                                        if (member.isActive) R.string.members_deactivate else R.string.members_reactivate,
                                    ),
                                )
                            }
                            TextButton(
                                onClick = { onRequestRemove(member.id) },
                                enabled = actionsEnabled,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.members_remove))
                            }
                        }
                    }
                }
            }
        }

        if (state.members.none { it.role == RealmRole.COLLABORATOR }) {
            EmptyStateCard(
                title = stringResource(R.string.members_empty_title),
                description = stringResource(R.string.members_empty),
            )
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
    if (state.editingId != null) {
        AlertDialog(
            onDismissRequest = onCancelEdit,
            title = { Text(stringResource(R.string.members_edit_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.editFirstname,
                        onValueChange = onEditFirstnameChange,
                        label = { Text(stringResource(R.string.signup_firstname)) },
                        enabled = !state.editing,
                        singleLine = true,
                        isError = state.editMissingFields && state.editFirstname.isBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.editLastname,
                        onValueChange = onEditLastnameChange,
                        label = { Text(stringResource(R.string.signup_lastname)) },
                        enabled = !state.editing,
                        singleLine = true,
                        isError = state.editMissingFields && state.editLastname.isBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.editEmail,
                        onValueChange = onEditEmailChange,
                        label = { Text(stringResource(R.string.login_email)) },
                        enabled = !state.editing,
                        singleLine = true,
                        isError = (state.editMissingFields && state.editEmail.isBlank()) || state.editEmailInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.editMissingFields) {
                        Text(
                            text = stringResource(R.string.members_edit_missing),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (state.editEmailInvalid) {
                        Text(
                            text = stringResource(R.string.members_edit_email_invalid),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    state.editError?.let { error ->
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
                TextButton(onClick = onConfirmEdit, enabled = !state.editing) {
                    Text(stringResource(R.string.members_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelEdit, enabled = !state.editing) {
                    Text(stringResource(R.string.members_cancel))
                }
            },
        )
    }
    if (state.resetId != null) {
        AlertDialog(
            onDismissRequest = onCancelResetPass,
            title = { Text(stringResource(R.string.members_reset_pass_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PasswordField(
                        value = state.resetPass,
                        onValueChange = onResetPassChange,
                        label = stringResource(R.string.members_reset_pass_new),
                        enabled = !state.resetting,
                        isError = state.resetTooShort,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PasswordField(
                        value = state.resetConfirm,
                        onValueChange = onResetConfirmChange,
                        label = stringResource(R.string.members_reset_pass_repeat),
                        enabled = !state.resetting,
                        isError = state.resetMismatch,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.resetTooShort) {
                        Text(
                            text = stringResource(R.string.members_reset_pass_too_short),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (state.resetMismatch) {
                        Text(
                            text = stringResource(R.string.error_password_mismatch),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    state.resetError?.let { error ->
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
                TextButton(onClick = onConfirmResetPass, enabled = !state.resetting) {
                    Text(stringResource(R.string.members_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelResetPass, enabled = !state.resetting) {
                    Text(stringResource(R.string.members_cancel))
                }
            },
        )
    }
    val pendingToggle = state.members.firstOrNull { it.id == state.pendingToggleId }
    if (state.pendingToggleId != null && pendingToggle != null) {
        val active = pendingToggle.isActive
        val pendingName = pendingToggle.fullName.takeIf { it.isNotBlank() } ?: pendingToggle.email
        AlertDialog(
            onDismissRequest = onCancelToggle,
            title = {
                Text(
                    stringResource(
                        if (active) {
                            R.string.members_deactivate_confirm_title
                        } else {
                            R.string.members_activate_confirm_title
                        },
                    ),
                )
            },
            text = {
                Text(toggleConfirmMessage(active, pendingName))
            },
            confirmButton = {
                TextButton(onClick = onConfirmToggle) {
                    Text(
                        stringResource(
                            if (active) {
                                R.string.members_deactivate_confirm_button
                            } else {
                                R.string.members_activate_confirm_button
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelToggle) {
                    Text(stringResource(R.string.members_cancel))
                }
            },
        )
    }
}

@Composable
private fun toggleConfirmMessage(active: Boolean, name: String): String = if (name.isNotBlank()) {
    stringResource(
        if (active) R.string.members_deactivate_confirm else R.string.members_activate_confirm,
        name,
    )
} else {
    stringResource(
        if (active) R.string.members_deactivate_confirm_generic else R.string.members_activate_confirm_generic,
    )
}
