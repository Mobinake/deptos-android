package com.deptos.android.feature.organization

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.ui.messageText

@Composable
fun OnboardingScreen(
    onCompleted: () -> Unit,
    viewModel: OrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showNextStep by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) {
            viewModel.consumeSaved()
            showNextStep = true
        }
    }

    if (showNextStep) {
        OnboardingNextStep(onContinue = onCompleted)
        return
    }

    OrganizationFormContent(
        state = state,
        onFormChange = viewModel::onFormChange,
        onSubmit = viewModel::submit,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        compact = true,
        header = {
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.onboarding_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        secondaryLabel = stringResource(R.string.onboarding_skip),
        onSecondary = { showNextStep = true },
        primaryLabel = stringResource(R.string.onboarding_save),
        onDiscard = viewModel::discardChanges,
    )
}

@Composable
private fun OnboardingNextStep(onContinue: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.onboarding_done_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.onboarding_done_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.onboarding_continue))
        }
    }
}

@Composable
fun OrganizationScreen(
    onBack: () -> Unit = {},
    viewModel: OrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    OrganizationFormContent(
        state = state,
        onFormChange = viewModel::onFormChange,
        onSubmit = viewModel::submit,
        modifier = Modifier.fillMaxSize(),
        header = {
            Text(
                text = stringResource(R.string.settings_organization),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        },
        primaryLabel = stringResource(R.string.org_save),
        onDiscard = {
            viewModel.discardChanges()
            onBack()
        },
    )
}

@Composable
fun OrganizationFormContent(
    state: OrganizationUiState,
    onFormChange: (OrganizationForm) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
    primaryLabel: String = stringResource(R.string.org_save),
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    compact: Boolean = false,
    onDiscard: () -> Unit = {},
) {
    val form = state.form
    val enabled = state.canEdit && !state.saving && !state.loading
    var optionalExpanded by rememberSaveable { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = state.hasChanges && !state.saving) {
        showDiscardDialog = true
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()

        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        }

        if (compact) {
            SectionTitle(stringResource(R.string.section_essentials))
            Field(
                value = form.name,
                label = stringResource(R.string.org_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(name = it)) },
            )
            Field(
                value = form.currency,
                label = stringResource(R.string.org_currency),
                enabled = enabled,
                onChange = { onFormChange(form.copy(currency = it)) },
            )
            Field(
                value = form.country,
                label = stringResource(R.string.org_country),
                enabled = enabled,
                onChange = { onFormChange(form.copy(country = it)) },
            )
            Field(
                value = form.contactEmail,
                label = stringResource(R.string.org_contact_email),
                enabled = enabled,
                keyboardType = KeyboardType.Email,
                onChange = { onFormChange(form.copy(contactEmail = it)) },
            )
            TextButton(
                onClick = { optionalExpanded = !optionalExpanded },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (optionalExpanded) {
                            R.string.onboarding_optional_hide
                        } else {
                            R.string.onboarding_optional_show
                        },
                    ),
                )
            }
            if (optionalExpanded) {
                SectionTitle(stringResource(R.string.section_general))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = form.isCompany,
                        onCheckedChange = { onFormChange(form.copy(isCompany = it)) },
                        enabled = enabled,
                    )
                    Text(stringResource(R.string.org_is_company))
                }
                Field(
                    value = form.legalName,
                    label = stringResource(R.string.org_legal_name),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(legalName = it)) },
                )
                Field(
                    value = form.taxId,
                    label = stringResource(R.string.org_tax_id),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(taxId = it)) },
                )
                Field(
                    value = form.legalStructure,
                    label = stringResource(R.string.org_legal_structure),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(legalStructure = it)) },
                )
                Field(
                    value = form.capital,
                    label = stringResource(R.string.org_capital),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(capital = it)) },
                )
                Field(
                    value = form.representative,
                    label = stringResource(R.string.org_representative),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(representative = it)) },
                )
                Field(
                    value = form.manager,
                    label = stringResource(R.string.org_manager),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(manager = it)) },
                )

                SectionTitle(stringResource(R.string.section_address))
                Field(
                    value = form.street1,
                    label = stringResource(R.string.org_street1),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(street1 = it)) },
                )
                Field(
                    value = form.street2,
                    label = stringResource(R.string.org_street2),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(street2 = it)) },
                )
                Field(
                    value = form.zipCode,
                    label = stringResource(R.string.org_zip),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(zipCode = it)) },
                )
                Field(
                    value = form.city,
                    label = stringResource(R.string.org_city),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(city = it)) },
                )
                Field(
                    value = form.state,
                    label = stringResource(R.string.org_state),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(state = it)) },
                )

                SectionTitle(stringResource(R.string.section_contact))
                Field(
                    value = form.contactName,
                    label = stringResource(R.string.org_contact_name),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(contactName = it)) },
                )
                Field(
                    value = form.contactPhone,
                    label = stringResource(R.string.org_contact_phone),
                    enabled = enabled,
                    keyboardType = KeyboardType.Phone,
                    onChange = { onFormChange(form.copy(contactPhone = it)) },
                )
                Field(
                    value = form.contactPhone2,
                    label = stringResource(R.string.org_contact_phone2),
                    enabled = enabled,
                    keyboardType = KeyboardType.Phone,
                    onChange = { onFormChange(form.copy(contactPhone2 = it)) },
                )

                SectionTitle(stringResource(R.string.section_bank))
                Field(
                    value = form.bankName,
                    label = stringResource(R.string.org_bank_name),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankName = it)) },
                )
                Field(
                    value = form.bankAccountName,
                    label = stringResource(R.string.org_bank_account_name),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankAccountName = it)) },
                )
                Field(
                    value = form.bankAccountNumber,
                    label = stringResource(R.string.org_bank_account_number),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankAccountNumber = it)) },
                )
                Field(
                    value = form.bankIban,
                    label = stringResource(R.string.org_bank_iban),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankIban = it)) },
                )
                Field(
                    value = form.bankBic,
                    label = stringResource(R.string.org_bank_bic),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankBic = it)) },
                )
                Field(
                    value = form.bankBranch,
                    label = stringResource(R.string.org_bank_branch),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(bankBranch = it)) },
                )

                SectionTitle(stringResource(R.string.section_regional))
                Field(
                    value = form.currencySymbol,
                    label = stringResource(R.string.org_currency_symbol),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(currencySymbol = it)) },
                )
                Field(
                    value = form.locale,
                    label = stringResource(R.string.org_locale),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(locale = it)) },
                )
                Field(
                    value = form.timezone,
                    label = stringResource(R.string.org_timezone),
                    enabled = enabled,
                    onChange = { onFormChange(form.copy(timezone = it)) },
                )

                SectionTitle(stringResource(R.string.section_document_identity))
                Field(
                    value = form.logoUrl,
                    label = stringResource(R.string.org_logo_url),
                    enabled = enabled,
                    keyboardType = KeyboardType.Uri,
                    onChange = { onFormChange(form.copy(logoUrl = it)) },
                )
                Field(
                    value = form.documentFooter,
                    label = stringResource(R.string.org_document_footer),
                    enabled = enabled,
                    multiline = true,
                    onChange = { onFormChange(form.copy(documentFooter = it)) },
                )
            }
        } else {
            SectionTitle(stringResource(R.string.section_general))
            Field(
                value = form.name,
                label = stringResource(R.string.org_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(name = it)) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = form.isCompany,
                    onCheckedChange = { onFormChange(form.copy(isCompany = it)) },
                    enabled = enabled,
                )
                Text(stringResource(R.string.org_is_company))
            }
            Field(
                value = form.legalName,
                label = stringResource(R.string.org_legal_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(legalName = it)) },
            )
            Field(
                value = form.taxId,
                label = stringResource(R.string.org_tax_id),
                enabled = enabled,
                onChange = { onFormChange(form.copy(taxId = it)) },
            )
            Field(
                value = form.legalStructure,
                label = stringResource(R.string.org_legal_structure),
                enabled = enabled,
                onChange = { onFormChange(form.copy(legalStructure = it)) },
            )
            Field(
                value = form.capital,
                label = stringResource(R.string.org_capital),
                enabled = enabled,
                onChange = { onFormChange(form.copy(capital = it)) },
            )
            Field(
                value = form.representative,
                label = stringResource(R.string.org_representative),
                enabled = enabled,
                onChange = { onFormChange(form.copy(representative = it)) },
            )
            Field(
                value = form.manager,
                label = stringResource(R.string.org_manager),
                enabled = enabled,
                onChange = { onFormChange(form.copy(manager = it)) },
            )

            SectionTitle(stringResource(R.string.section_address))
            Field(
                value = form.street1,
                label = stringResource(R.string.org_street1),
                enabled = enabled,
                onChange = { onFormChange(form.copy(street1 = it)) },
            )
            Field(
                value = form.street2,
                label = stringResource(R.string.org_street2),
                enabled = enabled,
                onChange = { onFormChange(form.copy(street2 = it)) },
            )
            Field(
                value = form.zipCode,
                label = stringResource(R.string.org_zip),
                enabled = enabled,
                onChange = { onFormChange(form.copy(zipCode = it)) },
            )
            Field(
                value = form.city,
                label = stringResource(R.string.org_city),
                enabled = enabled,
                onChange = { onFormChange(form.copy(city = it)) },
            )
            Field(
                value = form.state,
                label = stringResource(R.string.org_state),
                enabled = enabled,
                onChange = { onFormChange(form.copy(state = it)) },
            )
            Field(
                value = form.country,
                label = stringResource(R.string.org_country),
                enabled = enabled,
                onChange = { onFormChange(form.copy(country = it)) },
            )

            SectionTitle(stringResource(R.string.section_contact))
            Field(
                value = form.contactName,
                label = stringResource(R.string.org_contact_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(contactName = it)) },
            )
            Field(
                value = form.contactEmail,
                label = stringResource(R.string.org_contact_email),
                enabled = enabled,
                keyboardType = KeyboardType.Email,
                onChange = { onFormChange(form.copy(contactEmail = it)) },
            )
            Field(
                value = form.contactPhone,
                label = stringResource(R.string.org_contact_phone),
                enabled = enabled,
                keyboardType = KeyboardType.Phone,
                onChange = { onFormChange(form.copy(contactPhone = it)) },
            )
            Field(
                value = form.contactPhone2,
                label = stringResource(R.string.org_contact_phone2),
                enabled = enabled,
                keyboardType = KeyboardType.Phone,
                onChange = { onFormChange(form.copy(contactPhone2 = it)) },
            )

            SectionTitle(stringResource(R.string.section_bank))
            Field(
                value = form.bankName,
                label = stringResource(R.string.org_bank_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankName = it)) },
            )
            Field(
                value = form.bankAccountName,
                label = stringResource(R.string.org_bank_account_name),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankAccountName = it)) },
            )
            Field(
                value = form.bankAccountNumber,
                label = stringResource(R.string.org_bank_account_number),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankAccountNumber = it)) },
            )
            Field(
                value = form.bankIban,
                label = stringResource(R.string.org_bank_iban),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankIban = it)) },
            )
            Field(
                value = form.bankBic,
                label = stringResource(R.string.org_bank_bic),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankBic = it)) },
            )
            Field(
                value = form.bankBranch,
                label = stringResource(R.string.org_bank_branch),
                enabled = enabled,
                onChange = { onFormChange(form.copy(bankBranch = it)) },
            )

            SectionTitle(stringResource(R.string.section_regional))
            Field(
                value = form.currency,
                label = stringResource(R.string.org_currency),
                enabled = enabled,
                onChange = { onFormChange(form.copy(currency = it)) },
            )
            Field(
                value = form.currencySymbol,
                label = stringResource(R.string.org_currency_symbol),
                enabled = enabled,
                onChange = { onFormChange(form.copy(currencySymbol = it)) },
            )
            Field(
                value = form.locale,
                label = stringResource(R.string.org_locale),
                enabled = enabled,
                onChange = { onFormChange(form.copy(locale = it)) },
            )
            Field(
                value = form.timezone,
                label = stringResource(R.string.org_timezone),
                enabled = enabled,
                onChange = { onFormChange(form.copy(timezone = it)) },
            )

            SectionTitle(stringResource(R.string.section_document_identity))
            Field(
                value = form.logoUrl,
                label = stringResource(R.string.org_logo_url),
                enabled = enabled,
                keyboardType = KeyboardType.Uri,
                onChange = { onFormChange(form.copy(logoUrl = it)) },
            )
            Field(
                value = form.documentFooter,
                label = stringResource(R.string.org_document_footer),
                enabled = enabled,
                multiline = true,
                onChange = { onFormChange(form.copy(documentFooter = it)) },
            )
        }

        state.error?.let { error ->
            Text(
                text = error.messageText(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.saved) {
            Text(text = stringResource(R.string.org_saved), color = MaterialTheme.colorScheme.primary)
        }

        if (state.canEdit) {
            Button(
                onClick = onSubmit,
                enabled = !state.saving && !state.loading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.saving) stringResource(R.string.org_saving) else primaryLabel)
            }
        } else {
            Text(
                text = stringResource(R.string.settings_organization_readonly),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (secondaryLabel != null && onSecondary != null) {
            TextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) {
                Text(secondaryLabel)
            }
        }
    }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.form_discard_title)) },
            text = { Text(stringResource(R.string.form_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDiscard()
                    },
                ) {
                    Text(stringResource(R.string.form_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.form_discard_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Field(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}
