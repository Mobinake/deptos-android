package com.deptos.android.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.ui.PasswordField
import com.deptos.android.ui.messageText

@Composable
fun SettingsScreen(
    onOpenOrganization: () -> Unit,
    onOpenAccess: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onOpenEmails: () -> Unit = {},
    onOpenPaymentMethods: () -> Unit = {},
    onOpenInvoiceSeries: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsContent(
        state = state,
        onCurrentPasswordChange = viewModel::onCurrentPasswordChange,
        onNewPasswordChange = viewModel::onNewPasswordChange,
        onRepeatPasswordChange = viewModel::onRepeatPasswordChange,
        onChangePassword = viewModel::changePassword,
        onServerUrlChange = viewModel::onServerUrlChange,
        onSaveServerUrl = viewModel::saveServerUrl,
        onRequestLogout = viewModel::requestLogout,
        onCancelLogout = viewModel::cancelLogout,
        onConfirmLogout = viewModel::confirmLogout,
        onOpenOrganization = onOpenOrganization,
        onOpenAccess = onOpenAccess,
        onOpenHelp = onOpenHelp,
        onOpenTemplates = onOpenTemplates,
        onOpenEmails = onOpenEmails,
        onOpenPaymentMethods = onOpenPaymentMethods,
        onOpenInvoiceSeries = onOpenInvoiceSeries,
        onSmtpToEmailChange = viewModel::onSmtpToEmailChange,
        onTestSmtp = viewModel::testSmtp,
        onSelectLanguage = viewModel::selectLanguage,
    )
}

@Composable
fun SettingsContent(
    state: SettingsUiState,
    onCurrentPasswordChange: (String) -> Unit,
    onNewPasswordChange: (String) -> Unit,
    onRepeatPasswordChange: (String) -> Unit,
    onChangePassword: () -> Unit,
    onServerUrlChange: (String) -> Unit,
    onSaveServerUrl: () -> Unit,
    onRequestLogout: () -> Unit,
    onCancelLogout: () -> Unit,
    onConfirmLogout: () -> Unit,
    onOpenOrganization: () -> Unit,
    onOpenAccess: () -> Unit,
    onOpenHelp: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onOpenEmails: () -> Unit = {},
    onOpenPaymentMethods: () -> Unit = {},
    onOpenInvoiceSeries: () -> Unit = {},
    onSmtpToEmailChange: (String) -> Unit = {},
    onTestSmtp: () -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val cardColors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )

        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = stringResource(R.string.settings_profile), style = MaterialTheme.typography.titleSmall)
                Text(text = state.user?.fullName.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = state.user?.email.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        if (state.user?.role == RealmRole.OWNER) R.string.members_owner else R.string.members_collaborator,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { language ->
                        FilterChip(
                            selected = state.language == language,
                            onClick = { onSelectLanguage(language) },
                            label = {
                                Text(
                                    stringResource(
                                        when (language) {
                                            AppLanguage.SPANISH -> R.string.settings_language_spanish
                                            AppLanguage.PORTUGUESE -> R.string.settings_language_portuguese
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.settings_organization),
                    style = MaterialTheme.typography.titleSmall,
                )
                val organization = state.organization
                if (organization != null) {
                    Text(text = organization.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = listOf(organization.address.street1, organization.address.city)
                            .filter { it.isNotBlank() }
                            .joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${organization.currency} (${organization.currencySymbol}) · ${organization.timezone}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (organization.bankInfo.name.isNotBlank()) {
                        Text(
                            text = "${organization.bankInfo.name} · ${organization.bankInfo.accountNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.organizationError?.let { error ->
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (!state.canManageRealm) {
                    Text(
                        text = stringResource(R.string.settings_organization_readonly),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.canManageRealm) {
                    OutlinedButton(onClick = onOpenOrganization, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_edit_organization))
                    }
                    OutlinedButton(onClick = onOpenPaymentMethods, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_open_payment_methods))
                    }
                    OutlinedButton(onClick = onOpenInvoiceSeries, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_open_invoice_series))
                    }
                }
                if (state.canManageMembers) {
                    OutlinedButton(onClick = onOpenAccess, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_manage_access))
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_access_owner_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.canManageRealm) {
            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_smtp_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_smtp_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = state.smtpToEmail,
                        onValueChange = onSmtpToEmailChange,
                        label = { Text(stringResource(R.string.settings_smtp_to)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.smtpError?.let { error ->
                        Text(
                            text = error.messageText(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (state.smtpSent) {
                        Text(
                            text = stringResource(R.string.settings_smtp_sent),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    OutlinedButton(
                        onClick = onTestSmtp,
                        enabled = !state.smtpTesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.settings_smtp_test))
                    }
                }
            }
        }

        if (state.canViewDocuments) {
            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_documents_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_documents_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onOpenTemplates, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_open_templates))
                    }
                    OutlinedButton(onClick = onOpenEmails, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_open_emails))
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            val focusManager = LocalFocusManager.current
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.settings_password), style = MaterialTheme.typography.titleSmall)
                PasswordField(
                    value = state.currentPassword,
                    onValueChange = onCurrentPasswordChange,
                    label = stringResource(R.string.settings_current_password),
                    isError = state.passwordMissingFields && state.currentPassword.isBlank(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                PasswordField(
                    value = state.newPassword,
                    onValueChange = onNewPasswordChange,
                    label = stringResource(R.string.settings_new_password),
                    isError = state.passwordMissingFields && state.newPassword.isBlank(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Next) },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                PasswordField(
                    value = state.repeatPassword,
                    onValueChange = onRepeatPasswordChange,
                    label = stringResource(R.string.settings_repeat_password),
                    isError = state.passwordMismatch,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.passwordMismatch) {
                    Text(
                        text = stringResource(R.string.error_password_mismatch),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                state.passwordError?.let { error ->
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (state.passwordChanged) {
                    Text(
                        text = stringResource(R.string.settings_password_updated),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    onClick = onChangePassword,
                    enabled = !state.changingPassword,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_password_submit))
                }
            }
        }

        if (state.serverUrlEditable) {
            Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(R.string.settings_server), style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = state.serverUrl,
                        onValueChange = onServerUrlChange,
                        label = { Text(stringResource(R.string.settings_server_url)) },
                        singleLine = true,
                        isError = state.serverUrlError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.serverUrlError?.let { error ->
                        Text(
                            text = stringResource(
                                if (error == SettingsViewModel.SERVER_URL_BLANK) {
                                    R.string.error_required
                                } else {
                                    R.string.settings_server_invalid
                                },
                            ),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (state.serverUrlSaved) {
                        Text(
                            text = stringResource(R.string.settings_server_saved),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(onClick = onSaveServerUrl, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_server_save))
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = stringResource(R.string.settings_help_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(R.string.settings_help_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenHelp, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_open_help))
                }
            }
        }

        HorizontalDivider()
        if (state.pendingOps > 0) {
            Text(
                text = stringResource(R.string.dashboard_pending_ops, state.pendingOps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        OutlinedButton(onClick = onRequestLogout, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_logout))
        }
    }
    if (state.logoutConfirmVisible) {
        AlertDialog(
            onDismissRequest = onCancelLogout,
            title = { Text(stringResource(R.string.settings_logout)) },
            text = {
                Text(
                    if (state.pendingOps > 0) {
                        pluralStringResource(
                            R.plurals.settings_logout_pending_warning,
                            state.pendingOps,
                            state.pendingOps,
                        )
                    } else {
                        stringResource(R.string.settings_logout_confirm)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmLogout) {
                    Text(stringResource(R.string.settings_logout_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelLogout) {
                    Text(stringResource(R.string.settings_logout_cancel))
                }
            },
        )
    }
}
