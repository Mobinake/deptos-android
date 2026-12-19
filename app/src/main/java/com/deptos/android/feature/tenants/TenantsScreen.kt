package com.deptos.android.feature.tenants

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.pdf.PdfExportFiles
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.ui.CollapsibleSection
import com.deptos.android.ui.ContactAction
import com.deptos.android.ui.ContactActionsRow
import com.deptos.android.ui.DatePickerField
import com.deptos.android.ui.DeleteCheckDialog
import com.deptos.android.ui.DuplicateResourceKind
import com.deptos.android.ui.DuplicateWarningBanner
import com.deptos.android.ui.FormErrorScroller
import com.deptos.android.ui.LabeledCheckboxRow
import com.deptos.android.feature.emails.SendEmailDialog
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.copyActions
import com.deptos.android.ui.emailActions
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.phoneActions
import com.deptos.android.ui.messageText
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

@Composable
fun TenantsScreen(
    viewModel: TenantsViewModel = hiltViewModel(),
    onOpenRents: ((Int) -> Unit)? = null,
    onOpenDocuments: ((Int?, String?) -> Unit)? = null,
    onOpenEmails: ((Int?, String?) -> Unit)? = null,
    onOpenLeases: (() -> Unit)? = null,
    onOpenProperties: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalAppSnackbar.current
    val savedMessage = stringResource(R.string.tenant_saved)
    val deletedMessage = stringResource(R.string.tenant_deleted)
    val renewedMessage = stringResource(R.string.tenant_renewed)
    val depositSavedMessage = stringResource(R.string.tenant_deposit_saved)
    val terminatedMessage = stringResource(R.string.tenant_terminated_ok)
    LaunchedEffect(state.saved) {
        if (state.saved) {
            snackbar?.showSnackbar(savedMessage)
            viewModel.consumeSaved()
        }
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) {
            snackbar?.showSnackbar(deletedMessage)
            viewModel.consumeDeleted()
        }
    }
    LaunchedEffect(state.renewed) {
        if (state.renewed) {
            snackbar?.showSnackbar(renewedMessage)
            viewModel.consumeRenewed()
        }
    }
    LaunchedEffect(state.depositSaved) {
        if (state.depositSaved) {
            snackbar?.showSnackbar(depositSavedMessage)
            viewModel.consumeDepositSaved()
        }
    }
    LaunchedEffect(state.terminated) {
        if (state.terminated) {
            snackbar?.showSnackbar(terminatedMessage)
            viewModel.consumeTerminated()
        }
    }
    when {
        state.formVisible -> {
            TenantFormScreen(
                state = state,
                onFormChange = viewModel::onFormChange,
                onSubmit = viewModel::submit,
                onBack = viewModel::closeForm,
                onClearError = viewModel::clearError,
                onOpenLeases = onOpenLeases,
                onOpenProperties = onOpenProperties,
            )
        }
        state.detailLocalId != null -> {
            BackHandler(enabled = !state.deleting && !state.renewing && !state.terminating) {
                viewModel.closeDetail()
            }
            TenantDetailScreen(
                state = state,
                onBack = viewModel::closeDetail,
                onEdit = viewModel::openEditForm,
                onRequestDelete = viewModel::requestDelete,
                onConfirmDelete = viewModel::confirmDelete,
                onCancelDelete = viewModel::cancelDelete,
                onRetry = viewModel::retryConflict,
                onDiscard = viewModel::discardLocalChange,
                onRequestRenew = viewModel::requestRenew,
                onConfirmRenew = viewModel::confirmRenew,
                onCancelRenew = viewModel::cancelRenew,
                onAddDeposit = viewModel::addDeposit,
                onOpenTerminateDialog = viewModel::openTerminateDialog,
                onCloseTerminateDialog = viewModel::closeTerminateDialog,
                onTerminationDateChange = viewModel::onTerminationDateChange,
                onTerminationRefundAmountChange = viewModel::onTerminationRefundAmountChange,
                onFillFullDepositRefund = viewModel::fillFullDepositRefund,
                onTerminationRefundPaymentTypeChange = viewModel::onTerminationRefundPaymentTypeChange,
                onTerminationRefundReferenceChange = viewModel::onTerminationRefundReferenceChange,
                onTerminationNotesChange = viewModel::onTerminationNotesChange,
                onSubmitTermination = viewModel::submitTermination,
                onConsumeTerminationResult = viewModel::consumeTerminationResult,
                onOpenRents = onOpenRents,
                onOpenDocuments = onOpenDocuments,
                onOpenEmails = onOpenEmails,
                onOpenEmailDialog = viewModel::openEmailDialog,
                onCloseEmailDialog = viewModel::closeEmailDialog,
                onEmailToChange = viewModel::onEmailToChange,
                onEmailSubjectChange = viewModel::onEmailSubjectChange,
                onEmailBodyChange = viewModel::onEmailBodyChange,
                onEmailKindChange = viewModel::onEmailKindChange,
                onEmailTemplateSelect = viewModel::onEmailTemplateSelect,
                onEmailDocumentSelect = viewModel::onEmailDocumentSelect,
                onSubmitEmail = viewModel::submitEmail,
                onConsumeEmailSent = viewModel::consumeEmailSent,
                onGenerateContractSummary = viewModel::generateContractSummary,
                onConsumeGeneratedPdf = viewModel::consumeGeneratedPdf,
                onClearError = viewModel::clearError,
            )
        }
        else -> TenantListScreen(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onStatusChange = viewModel::onStatusFilterChange,
            onBuildingChange = viewModel::onBuildingFilterChange,
            onSortChange = viewModel::onSortOrderChange,
            onClearFilters = viewModel::clearFilters,
            onCreate = viewModel::openCreateForm,
            onOpen = viewModel::openDetail,
            onRetry = viewModel::retryConflict,
            onDiscard = viewModel::discardLocalChange,
            onClearError = viewModel::clearError,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TenantListScreen(
    state: TenantsUiState,
    onQueryChange: (String) -> Unit,
    onStatusChange: (TenantStatus?) -> Unit,
    onBuildingChange: (Int?) -> Unit,
    onSortChange: (TenantSortOrder) -> Unit,
    onClearFilters: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onClearError: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(R.string.tenants_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.statusFilter == null,
                onClick = { onStatusChange(null) },
                label = { Text(stringResource(R.string.tenants_filter_all)) },
            )
            TenantStatus.entries.forEach { status ->
                FilterChip(
                    selected = state.statusFilter == status,
                    onClick = { onStatusChange(status) },
                    label = { Text(status.label()) },
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TenantSortOrder.entries.forEach { order ->
                FilterChip(
                    selected = state.sortOrder == order,
                    onClick = { onSortChange(order) },
                    label = { Text(tenantSortLabel(order)) },
                )
            }
        }
        if (state.buildings.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.buildingFilterId == null,
                    onClick = { onBuildingChange(null) },
                    label = { Text(stringResource(R.string.properties_building_all)) },
                )
                state.buildings.forEach { building ->
                    val buildingId = building.serverId ?: return@forEach
                    FilterChip(
                        selected = state.buildingFilterId == buildingId,
                        onClick = { onBuildingChange(buildingId) },
                        label = { Text(building.name) },
                    )
                }
            }
        }
        if (state.canWrite) {
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.tenant_new))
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
                TextButton(onClick = onClearError) { Text(stringResource(R.string.tenant_cancel)) }
            }
        }
        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else if (state.tenants.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        if (state.hasAnyData) R.string.tenants_empty else R.string.tenants_empty_no_data,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.hasAnyData) {
                    if (state.hasActiveFilters) {
                        TextButton(onClick = onClearFilters) {
                            Text(stringResource(R.string.tenants_clear_filters))
                        }
                    }
                } else if (state.canWrite) {
                    Button(onClick = onCreate) {
                        Text(stringResource(R.string.tenant_new))
                    }
                }
            }
        } else {
            val propertyNamesById = remember(state.properties) {
                state.properties.mapNotNull { prop -> prop.serverId?.let { it to prop.name } }.toMap()
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.tenants, key = { it.localId }) { tenant ->
                    val assignedNames = tenant.properties.mapNotNull { propertyNamesById[it.propertyId] }
                    TenantCard(
                        tenant = tenant,
                        propertyNames = assignedNames,
                        canWrite = state.canWrite,
                        onClick = { onOpen(tenant.localId) },
                        onRetry = { onRetry(tenant.localId) },
                        onDiscard = { onDiscard(tenant.localId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun tenantSortLabel(order: TenantSortOrder): String = stringResource(
    when (order) {
        TenantSortOrder.NAME_ASC -> R.string.sort_name_asc
        TenantSortOrder.NAME_DESC -> R.string.sort_name_desc
        TenantSortOrder.END_DATE_ASC -> R.string.sort_end_date_asc
    },
)

@Composable
private fun TenantCard(
    tenant: Tenant,
    propertyNames: List<String>,
    canWrite: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = tenant.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (propertyNames.isNotEmpty()) {
                Text(
                    text = propertyNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = buildString {
                    append(tenant.status.label())
                    tenant.reference?.let { append(" · $it") }
                    tenant.city?.let { append(" · $it") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${formatDisplayDate(tenant.beginDate)} → ${formatDisplayDate(tenant.endDate)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (tenant.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(
                    status = tenant.syncStatus,
                    canWrite = canWrite,
                    onRetry = onRetry,
                    onDiscard = onDiscard,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TenantDetailScreen(
    state: TenantsUiState,
    onBack: () -> Unit,
    onEdit: (Tenant) -> Unit,
    onRequestDelete: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onRequestRenew: (String) -> Unit,
    onConfirmRenew: () -> Unit,
    onCancelRenew: () -> Unit,
    onAddDeposit: (String, SecurityDepositDraft) -> Unit,
    onOpenTerminateDialog: () -> Unit,
    onCloseTerminateDialog: () -> Unit,
    onTerminationDateChange: (String) -> Unit,
    onTerminationRefundAmountChange: (String) -> Unit,
    onFillFullDepositRefund: () -> Unit,
    onTerminationRefundPaymentTypeChange: (PaymentType) -> Unit,
    onTerminationRefundReferenceChange: (String) -> Unit,
    onTerminationNotesChange: (String) -> Unit,
    onSubmitTermination: () -> Unit,
    onConsumeTerminationResult: () -> Unit,
    onOpenRents: ((Int) -> Unit)? = null,
    onOpenDocuments: ((Int?, String?) -> Unit)? = null,
    onOpenEmails: ((Int?, String?) -> Unit)? = null,
    onOpenEmailDialog: (Tenant) -> Unit,
    onCloseEmailDialog: () -> Unit,
    onEmailToChange: (String) -> Unit,
    onEmailSubjectChange: (String) -> Unit,
    onEmailBodyChange: (String) -> Unit,
    onEmailKindChange: (com.deptos.android.domain.model.EmailKind) -> Unit,
    onEmailTemplateSelect: (Int?) -> Unit,
    onEmailDocumentSelect: (Int?) -> Unit,
    onSubmitEmail: (Tenant) -> Unit,
    onConsumeEmailSent: () -> Unit,
    onGenerateContractSummary: () -> Unit,
    onConsumeGeneratedPdf: () -> Unit,
    onClearError: () -> Unit,
) {
    var depositDialogVisible by rememberSaveable { mutableStateOf(false) }
    var moreActionsExpanded by rememberSaveable { mutableStateOf(false) }
    val tenant = state.detail
    val countLabels = remember {
        mapOf(
            "rents" to R.string.delete_count_rents,
            "rent_payments" to R.string.delete_count_rent_payments,
            "deposit_entries" to R.string.delete_count_deposit_entries,
            "documents" to R.string.delete_count_documents,
            "contacts" to R.string.delete_count_contacts,
            "property_assignments" to R.string.delete_count_property_assignments,
        )
    }
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val shareFailedMessage = stringResource(R.string.pdf_share_failed)
    val emailSentMessage = stringResource(R.string.emails_sent_ok)
    LaunchedEffect(state.generatedPdf) {
        state.generatedPdf?.let { file ->
            if (!PdfExportFiles.share(context, file)) snackbar?.showSnackbar(shareFailedMessage)
            onConsumeGeneratedPdf()
        }
    }
    LaunchedEffect(state.emailSent) {
        if (state.emailSent) {
            snackbar?.showSnackbar(emailSentMessage)
            onConsumeEmailSent()
        }
    }
    LaunchedEffect(state.depositSaved) {
        if (state.depositSaved) {
            depositDialogVisible = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !state.deleting && !state.renewing && !state.terminating) {
                Text(stringResource(R.string.tenant_back))
            }
            Text(
                text = stringResource(R.string.tenant_detail),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (!state.isOnline && state.canWrite && tenant?.status == TenantStatus.ACTIVE) {
            OfflineNoticeBanner(stringResource(R.string.tenant_offline_banner))
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearError) { Text(stringResource(R.string.tenant_cancel)) }
            }
        }
        if (tenant == null) {
            Text(
                text = stringResource(R.string.tenant_not_found),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(text = tenant.name, style = MaterialTheme.typography.headlineSmall)
            DetailRow(stringResource(R.string.tenant_status), tenant.status.label())
            DetailRow(
                stringResource(R.string.tenant_reference),
                tenant.reference.orEmpty(),
                actions = copyActions(tenant.reference.orEmpty()),
            )
            DetailRow(
                stringResource(R.string.tenant_lease),
                leaseNameForId(tenant.leaseId.toString(), state.leases)
                    ?: stringResource(R.string.tenant_lease_unknown),
            )
            DetailRow(stringResource(R.string.tenant_company), tenant.company.orEmpty())
            DetailRow(stringResource(R.string.tenant_manager), tenant.manager.orEmpty())
            DetailRow(stringResource(R.string.tenant_legal_form), tenant.legalForm.orEmpty())
            DetailRow(
                stringResource(R.string.tenant_tax_id),
                tenant.taxId.orEmpty(),
                actions = copyActions(tenant.taxId.orEmpty()),
            )
            DetailRow(
                stringResource(R.string.tenant_capital),
                tenant.capital
                    ?.takeIf { it.isNotBlank() }
                    ?.let { MoneyFormat.format(MoneyFormat.parse(it), state.currencySymbol) }
                    .orEmpty(),
            )
            DetailRow(
                stringResource(R.string.tenant_section_address),
                listOfNotNull(
                    tenant.street1,
                    tenant.street2,
                    tenant.zipCode,
                    tenant.city,
                    tenant.state,
                    tenant.country,
                )
                    .filter { it.isNotBlank() }
                    .joinToString(", "),
            )
            DetailRow(stringResource(R.string.tenant_begin_date), formatDisplayDate(tenant.beginDate))
            DetailRow(stringResource(R.string.tenant_end_date), formatDisplayDate(tenant.endDate))
            DetailRow(stringResource(R.string.tenant_termination_date), tenant.terminationDate.orEmpty())
            DetailRow(
                stringResource(R.string.tenant_is_vat),
                if (tenant.isVat) tenant.vatRatio else "—",
            )
            DetailRow(
                stringResource(R.string.tenant_discount),
                MoneyFormat.format(MoneyFormat.parse(tenant.discount), state.currencySymbol),
            )
            DetailRow(
                stringResource(R.string.tenant_expected_deposit),
                tenant.expectedSecurityDeposit
                    ?.takeIf { it.isNotBlank() }
                    ?.let { MoneyFormat.format(MoneyFormat.parse(it), state.currencySymbol) }
                    .orEmpty(),
            )
            DetailRow(
                stringResource(R.string.tenant_deposit_balance),
                MoneyFormat.format(MoneyFormat.parse(tenant.depositBalance), state.currencySymbol),
            )
            DetailRow(stringResource(R.string.tenant_renewal_count), tenant.renewalCount.toString())
            DetailRow(stringResource(R.string.tenant_last_renewed), tenant.lastRenewedAt.orEmpty())
            SyncStatusBadge(
                status = tenant.syncStatus,
                canWrite = state.canWrite,
                onRetry = if (state.canWrite) {
                    { onRetry(tenant.localId) }
                } else {
                    null
                },
                onDiscard = if (state.canWrite) {
                    { onDiscard(tenant.localId) }
                } else {
                    null
                },
            )
            val tenantServerId = tenant.serverId
            if (tenantServerId != null && onOpenRents != null) {
                OutlinedButton(onClick = { onOpenRents(tenantServerId) }) {
                    Text(stringResource(R.string.tenant_view_rents))
                }
            }
            if (tenantServerId != null && onOpenDocuments != null) {
                OutlinedButton(onClick = { onOpenDocuments(tenantServerId, tenant.name) }) {
                    Text(stringResource(R.string.tenant_open_documents))
                }
            }
            if (tenantServerId != null && onOpenEmails != null) {
                OutlinedButton(onClick = { onOpenEmails(tenantServerId, tenant.name) }) {
                    Text(stringResource(R.string.tenant_open_emails))
                }
            }
            OutlinedButton(onClick = onGenerateContractSummary) {
                Text(stringResource(R.string.tenant_generate_contract_summary))
            }
            if (state.canWriteDocuments) {
                OutlinedButton(onClick = { onOpenEmailDialog(tenant) }) {
                    Text(stringResource(R.string.tenant_send_email))
                }
            }
            SectionTitle(stringResource(R.string.tenant_section_contacts))
            if (tenant.contacts.isEmpty()) {
                MutedText(stringResource(R.string.tenant_contacts_empty))
            } else {
                tenant.contacts.forEach { contact ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(contact.name, fontWeight = FontWeight.SemiBold)
                            contact.email?.takeIf { it.isNotBlank() }?.let { email ->
                                Text(email, style = MaterialTheme.typography.bodySmall)
                                ContactActionsRow(actions = emailActions(email), value = email)
                            }
                            listOfNotNull(contact.phone1, contact.phone2)
                                .filter { it.isNotBlank() }
                                .forEach { phone ->
                                    Text(phone, style = MaterialTheme.typography.bodySmall)
                                    ContactActionsRow(actions = phoneActions(phone), value = phone)
                                }
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.tenant_section_properties))
            if (tenant.properties.isEmpty()) {
                MutedText(stringResource(R.string.tenant_properties_empty))
            } else {
                tenant.properties.forEach { property ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = propertyName(property.propertyId, state.properties),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${stringResource(R.string.tenant_property_rent)}: " +
                                    MoneyFormat.format(
                                        MoneyFormat.parse(property.rent),
                                        state.currencySymbol,
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            property.entryDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_entry_date)}: ${formatDisplayDate(it)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            property.exitDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_exit_date)}: ${formatDisplayDate(it)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            property.expenses.forEach { expense ->
                                val dates = listOfNotNull(expense.beginDate, expense.endDate)
                                    .map(::formatDisplayDate)
                                    .joinToString(" → ")
                                Text(
                                    text = "${expense.title}: " +
                                        MoneyFormat.format(
                                            MoneyFormat.parse(expense.amount),
                                            state.currencySymbol,
                                        ) +
                                        if (dates.isNotBlank()) " ($dates)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
            SectionTitle(stringResource(R.string.tenant_section_deposits))
            if (tenant.deposits.isEmpty()) {
                MutedText(stringResource(R.string.tenant_deposits_empty))
            } else {
                tenant.deposits.forEach { deposit ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "${deposit.kind.label()} · " +
                                    MoneyFormat.format(
                                        MoneyFormat.parse(deposit.amount),
                                        state.currencySymbol,
                                    ),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${formatDisplayDate(deposit.date)} · ${
                                    deposit.paymentMethodLabel?.takeIf { it.isNotBlank() }
                                        ?: deposit.paymentType.label()
                                }",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            deposit.reference?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                                ContactActionsRow(actions = copyActions(it), value = it)
                            }
                        }
                    }
                }
            }
            if (state.canWrite) {
                val actions = tenantDetailActions(
                    canWrite = state.canWrite,
                    status = tenant.status,
                    online = state.isOnline,
                    hasServerId = tenant.serverId != null,
                    busy = state.deleting || state.renewing || state.terminating ||
                        state.depositSaving || state.saving,
                )
                if (tenant.status == TenantStatus.TERMINATED) {
                    MutedText(stringResource(R.string.tenant_terminated_actions_hint))
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onEdit(tenant) },
                        enabled = actions.canEdit,
                    ) {
                        Text(stringResource(R.string.tenant_edit))
                    }
                    if (tenant.status == TenantStatus.ACTIVE) {
                        Button(
                            onClick = { onRequestRenew(tenant.localId) },
                            enabled = actions.canRenew,
                        ) {
                            Text(
                                stringResource(
                                    if (state.renewing) R.string.tenant_renewing else R.string.tenant_renew,
                                ),
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenTerminateDialog,
                            enabled = actions.canTerminate,
                        ) {
                            Text(
                                text = stringResource(
                                    if (state.terminating) R.string.tenant_terminating else R.string.tenant_terminate,
                                ),
                                color = if (actions.canTerminate) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    Box {
                        OutlinedButton(
                            onClick = { moreActionsExpanded = true },
                            enabled = !state.deleting && !state.renewing && !state.terminating,
                        ) {
                            Text(stringResource(R.string.tenant_more_actions))
                        }
                        DropdownMenu(
                            expanded = moreActionsExpanded,
                            onDismissRequest = { moreActionsExpanded = false },
                        ) {
                            if (tenant.status == TenantStatus.ACTIVE) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tenant_deposit_add)) },
                                    onClick = {
                                        moreActionsExpanded = false
                                        depositDialogVisible = true
                                    },
                                    enabled = actions.canAddMovement,
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.tenant_delete),
                                        color = if (actions.canDelete) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                },
                                onClick = {
                                    moreActionsExpanded = false
                                    onRequestDelete(tenant.localId)
                                },
                                enabled = actions.canDelete,
                            )
                        }
                    }
                }
                if (!state.isOnline && tenant.status == TenantStatus.ACTIVE) {
                    MutedText(stringResource(R.string.tenant_terminate_offline_hint))
                }
            } else {
                MutedText(stringResource(R.string.tenant_actions_owner_only))
            }
        }
    }
    if (state.deleteCheckVisible && tenant != null) {
        DeleteCheckDialog(
            title = stringResource(R.string.tenant_delete),
            intro = stringResource(R.string.tenant_delete_confirm),
            confirmLabel = stringResource(R.string.tenant_confirm_delete),
            cancelLabel = stringResource(R.string.tenant_cancel),
            check = state.deleteCheck,
            loading = state.deleteCheckLoading,
            failure = state.deleteCheckError,
            blockedFallback = stringResource(R.string.delete_check_blocked_fallback),
            unverifiedMessage = stringResource(R.string.delete_check_unverified),
            countLabels = countLabels,
            onConfirm = onConfirmDelete,
            onDismiss = onCancelDelete,
        )
    }
    if (state.pendingRenewLocalId != null) {
        AlertDialog(
            onDismissRequest = onCancelRenew,
            title = { Text(stringResource(R.string.tenant_renew)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.tenant_renew_confirm))
                    val preview = state.renewPreview
                    if (preview != null) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.tenant_renew_preview_title),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                SettlementRow(
                                    label = stringResource(R.string.tenant_renew_current_end_label),
                                    value = formatDisplayDate(preview.currentEndDate),
                                )
                                SettlementRow(
                                    label = stringResource(R.string.tenant_renew_new_end_label),
                                    value = formatDisplayDate(preview.newEndDate),
                                    bold = true,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.tenant_renew_preview_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmRenew) {
                    Text(stringResource(R.string.tenant_renew_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelRenew) {
                    Text(stringResource(R.string.tenant_cancel))
                }
            },
        )
    }
    if (depositDialogVisible && tenant != null) {
        DepositDialog(
            saving = state.depositSaving,
            paymentMethods = state.paymentMethods,
            error = state.error?.messageText(),
            onDismiss = { depositDialogVisible = false },
            onConfirm = { draft -> onAddDeposit(tenant.localId, draft) },
        )
    }
    if (state.terminateDialogVisible && tenant != null) {
        TerminateTenantDialog(
            state = state,
            tenant = tenant,
            onDismiss = onCloseTerminateDialog,
            onDateChange = onTerminationDateChange,
            onRefundAmountChange = onTerminationRefundAmountChange,
            onFillFullRefund = onFillFullDepositRefund,
            onPaymentTypeChange = onTerminationRefundPaymentTypeChange,
            onReferenceChange = onTerminationRefundReferenceChange,
            onNotesChange = onTerminationNotesChange,
            onConfirm = onSubmitTermination,
        )
    }
    state.terminationResult?.let { result ->
        TerminationSettlementDialog(
            result = result,
            currencySymbol = state.currencySymbol,
            onDismiss = onConsumeTerminationResult,
        )
    }
    if (state.emailDialogVisible && tenant != null) {
        SendEmailDialog(
            toEmail = state.emailTo,
            subject = state.emailSubject,
            body = state.emailBody,
            kind = state.emailKind,
            templates = state.templates,
            documents = state.documents.filter { it.tenantId == null || it.tenantId == tenant.serverId },
            selectedTemplateId = state.emailTemplateId,
            selectedDocumentId = state.emailDocumentId,
            sending = state.emailSending,
            error = state.error?.messageText(),
            onToChange = onEmailToChange,
            onSubjectChange = onEmailSubjectChange,
            onBodyChange = onEmailBodyChange,
            onKindChange = onEmailKindChange,
            onTemplateSelect = onEmailTemplateSelect,
            onDocumentSelect = onEmailDocumentSelect,
            onSubmit = { onSubmitEmail(tenant) },
            onDismiss = onCloseEmailDialog,
        )
    }
}

@Composable
private fun TerminateTenantDialog(
    state: TenantsUiState,
    tenant: Tenant,
    onDismiss: () -> Unit,
    onDateChange: (String) -> Unit,
    onRefundAmountChange: (String) -> Unit,
    onFillFullRefund: () -> Unit,
    onPaymentTypeChange: (PaymentType) -> Unit,
    onReferenceChange: (String) -> Unit,
    onNotesChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val enabled = !state.terminating
    val received = tenant.deposits
        .filter { it.kind == SecurityDepositKind.ENTRY }
        .fold(BigDecimal.ZERO) { acc, item -> acc.add(MoneyFormat.parse(item.amount)) }
        .setScale(2, RoundingMode.HALF_UP)
    val refunded = tenant.deposits
        .filter { it.kind == SecurityDepositKind.REFUND }
        .fold(BigDecimal.ZERO) { acc, item -> acc.add(MoneyFormat.parse(item.amount)) }
        .setScale(2, RoundingMode.HALF_UP)
    val balance = MoneyFormat.parse(tenant.depositBalance)
    val parsedRefund = state.terminationRefundAmount.trim().toBigDecimalOrNull()
    val hasPositiveRefund = parsedRefund != null && parsedRefund > BigDecimal.ZERO

    AlertDialog(
        onDismissRequest = { if (!state.terminating) onDismiss() },
        title = { Text(stringResource(R.string.tenant_terminate)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.isOnline) {
                    OfflineNoticeBanner(stringResource(R.string.tenant_terminate_online_required))
                }
                Text(
                    text = stringResource(R.string.tenant_terminate_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.tenant_terminate_deposit_summary),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        SettlementRow(
                            label = stringResource(R.string.tenant_terminate_deposit_received),
                            value = MoneyFormat.format(received, state.currencySymbol),
                        )
                        SettlementRow(
                            label = stringResource(R.string.tenant_terminate_deposit_refunded),
                            value = MoneyFormat.format(refunded, state.currencySymbol),
                        )
                        SettlementRow(
                            label = stringResource(R.string.tenant_terminate_deposit_balance),
                            value = MoneyFormat.format(balance, state.currencySymbol),
                            bold = true,
                        )
                    }
                }
                DatePickerField(
                    value = state.terminationDate,
                    label = stringResource(R.string.tenant_terminate_date),
                    enabled = enabled,
                    error = if (state.terminationDateError) {
                        stringResource(R.string.tenant_terminate_date_error)
                    } else {
                        null
                    },
                    onChange = onDateChange,
                )
                OutlinedTextField(
                    value = state.terminationRefundAmount,
                    onValueChange = onRefundAmountChange,
                    label = { Text(stringResource(R.string.tenant_terminate_refund_amount)) },
                    enabled = enabled,
                    singleLine = true,
                    isError = state.terminationRefundAmountError,
                    supportingText = if (state.terminationRefundAmountError) {
                        { Text(stringResource(R.string.tenant_terminate_refund_amount_error)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (balance > BigDecimal.ZERO) {
                    OutlinedButton(
                        onClick = onFillFullRefund,
                        enabled = enabled,
                    ) {
                        Text(stringResource(R.string.tenant_terminate_refund_full))
                    }
                }
                state.terminationPreview?.let { preview ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.tenant_terminate_preview_title),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            SettlementRow(
                                label = stringResource(R.string.tenant_terminate_preview_deposit_balance),
                                value = MoneyFormat.format(preview.depositBalance, state.currencySymbol),
                            )
                            SettlementRow(
                                label = stringResource(R.string.tenant_terminate_preview_refund),
                                value = MoneyFormat.format(preview.refundAmount, state.currencySymbol),
                            )
                            SettlementRow(
                                label = stringResource(R.string.tenant_terminate_preview_deposit_after),
                                value = MoneyFormat.format(preview.resultingDepositBalance, state.currencySymbol),
                                bold = true,
                            )
                            val futurePeriods = preview.futurePeriods
                            if (futurePeriods != null) {
                                SettlementRow(
                                    label = stringResource(R.string.tenant_terminate_preview_future_periods),
                                    value = futurePeriods.toString(),
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.tenant_terminate_preview_invalid_date),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Text(
                                text = stringResource(R.string.tenant_terminate_preview_rent_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (hasPositiveRefund) {
                    Text(
                        text = stringResource(R.string.tenant_terminate_refund_payment_type),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PaymentType.entries.forEach { option ->
                            FilterChip(
                                selected = state.terminationRefundPaymentType == option,
                                onClick = { if (enabled) onPaymentTypeChange(option) },
                                enabled = enabled,
                                label = { Text(option.label()) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.terminationRefundReference,
                        onValueChange = onReferenceChange,
                        label = { Text(stringResource(R.string.tenant_terminate_refund_reference)) },
                        enabled = enabled,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = state.terminationNotes,
                    onValueChange = onNotesChange,
                    label = { Text(stringResource(R.string.tenant_terminate_notes)) },
                    enabled = enabled,
                    maxLines = 3,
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
            TextButton(
                onClick = onConfirm,
                enabled = state.isOnline && tenant.serverId != null && !state.terminating,
            ) {
                Text(
                    text = stringResource(
                        if (state.terminating) R.string.tenant_terminating else R.string.tenant_terminate_confirm,
                    ),
                    color = if (state.isOnline && tenant.serverId != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.terminating) {
                Text(stringResource(R.string.tenant_cancel))
            }
        },
    )
}

@Composable
private fun TerminationSettlementDialog(
    result: TenantTerminationResult,
    currencySymbol: String,
    onDismiss: () -> Unit,
) {
    val settlement = result.settlement
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tenant_settlement_title)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_termination_date),
                    value = settlement.terminationDate,
                )
                HorizontalDivider()
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_final_rent_balance),
                    value = MoneyFormat.format(settlement.finalRentBalance, currencySymbol),
                    bold = true,
                )
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_deposit_received),
                    value = MoneyFormat.format(settlement.depositReceived, currencySymbol),
                )
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_deposit_refunded),
                    value = MoneyFormat.format(settlement.depositRefunded, currencySymbol),
                )
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_deposit_net),
                    value = MoneyFormat.format(settlement.depositNet, currencySymbol),
                )
                HorizontalDivider()
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_net),
                    value = MoneyFormat.format(settlement.netSettlement, currencySymbol),
                    bold = true,
                )
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_closed_future_rents),
                    value = settlement.closedFutureRentsCount.toString(),
                )
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_recalculated_rents),
                    value = settlement.recalculatedRentsCount.toString(),
                )
                settlement.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    DetailRow(stringResource(R.string.tenant_settlement_notes), notes)
                }
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.tenant_settlement_released_properties),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (result.releasedProperties.isEmpty()) {
                    MutedText(stringResource(R.string.tenant_settlement_released_empty))
                } else {
                    result.releasedProperties.forEach { released ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = released.propertyName,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val statusLabel = stringResource(
                                        if (released.status == Property.STATUS_OCCUPIED) {
                                            R.string.property_status_occupied
                                        } else {
                                            R.string.property_status_vacant
                                        },
                                    )
                                    Surface(
                                        color = if (released.status == Property.STATUS_OCCUPIED) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                val rangeText = released.entryDate?.let { entry ->
                                    stringResource(
                                        R.string.tenant_settlement_period_range,
                                        formatDisplayDate(entry),
                                        formatDisplayDate(released.exitDate),
                                    )
                                } ?: stringResource(
                                    R.string.tenant_settlement_exit_date,
                                    formatDisplayDate(released.exitDate),
                                )
                                Text(
                                    text = rangeText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tenant_settlement_close))
            }
        },
    )
}

@Composable
private fun SettlementRow(
    label: String,
    value: String,
    bold: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

internal fun depositDraftForSelection(
    kind: String,
    amount: String,
    date: String,
    selectedCode: String,
    reference: String,
    paymentMethods: List<PaymentMethod>,
): SecurityDepositDraft {
    val selectedMethod = paymentMethods.firstOrNull { it.code == selectedCode }
    val paymentType = when {
        selectedMethod == null -> PaymentType.fromWire(selectedCode)
        selectedMethod.isStandard -> PaymentType.fromWire(selectedMethod.code)
        else -> PaymentType.OTHER
    }
    return SecurityDepositDraft(
        kind = SecurityDepositKind.fromWire(kind),
        amount = amount.trim(),
        date = date.trim(),
        paymentType = paymentType,
        reference = reference.trim(),
        paymentMethod = selectedMethod?.takeIf { !it.isStandard }?.code,
    )
}

@Composable
private fun DepositDialog(
    saving: Boolean,
    paymentMethods: List<PaymentMethod>,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (SecurityDepositDraft) -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf(SecurityDepositKind.ENTRY.wire) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var paymentType by rememberSaveable { mutableStateOf(PaymentType.TRANSFER.wire) }
    var reference by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.tenant_deposit_add)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.tenant_deposit_kind), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecurityDepositKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option.wire,
                            onClick = { kind = option.wire },
                            label = { Text(option.label()) },
                        )
                    }
                }
                TenantField(amount, stringResource(R.string.tenant_deposit_amount), true, KeyboardType.Decimal) {
                    amount = it
                }
                DatePickerField(
                    value = date,
                    label = stringResource(R.string.tenant_deposit_date),
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                    onChange = { date = it },
                )
                Text(stringResource(R.string.tenant_deposit_payment_type), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (paymentMethods.isEmpty()) {
                        PaymentType.entries.forEach { option ->
                            FilterChip(
                                selected = paymentType == option.wire,
                                onClick = { paymentType = option.wire },
                                label = { Text(option.label()) },
                            )
                        }
                    } else {
                        paymentMethods.forEach { method ->
                            FilterChip(
                                selected = paymentType == method.code,
                                onClick = { paymentType = method.code },
                                label = { Text(method.name) },
                            )
                        }
                    }
                }
                TenantField(reference, stringResource(R.string.tenant_deposit_reference), true) { reference = it }
                if (!error.isNullOrBlank()) {
                    Text(text = error, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    onConfirm(
                        depositDraftForSelection(
                            kind = kind,
                            amount = amount,
                            date = date,
                            selectedCode = paymentType,
                            reference = reference,
                            paymentMethods = paymentMethods,
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.tenant_deposit_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.tenant_cancel))
            }
        },
    )
}

private enum class TenantFormSection(val titleRes: Int, val defaultExpanded: Boolean) {
    PERSONAL(R.string.tenant_section_personal, true),
    ADDRESS(R.string.tenant_section_address, false),
    DATES(R.string.tenant_section_dates, true),
    LEASE(R.string.tenant_section_lease, true),
    BILLING(R.string.tenant_section_billing, true),
    CONTACTS(R.string.tenant_section_contacts, false),
    PROPERTIES(R.string.tenant_section_properties, true),
}

private const val KEY_TENANT_NAME = "tenant_name"
private const val KEY_TENANT_CAPITAL = "tenant_capital"
private const val KEY_TENANT_BEGIN_DATE = "tenant_begin_date"
private const val KEY_TENANT_LEASE_ID = "tenant_lease_id"
private const val KEY_TENANT_VAT_RATIO = "tenant_vat_ratio"
private const val KEY_TENANT_DISCOUNT = "tenant_discount"
private const val KEY_TENANT_DEPOSIT = "tenant_deposit"
private const val KEY_TENANT_CONTACT_ADD = "tenant_contact_add"
private const val KEY_TENANT_PROPERTY_ADD = "tenant_property_add"

private fun tenantContactKey(index: Int, field: String): String = "tenant_contact_${index}_$field"

private fun tenantPropertyKey(index: Int, field: String): String = "tenant_property_${index}_$field"

private fun tenantExpenseKey(propertyIndex: Int, expenseIndex: Int, field: String): String =
    "tenant_property_${propertyIndex}_expense_${expenseIndex}_$field"

private fun firstPropertyRentError(form: TenantForm): String? {
    form.properties.forEachIndexed { index, property ->
        if (property.hasRentValueError()) return tenantPropertyKey(index, "rent")
        if (property.hasEntryDateError()) return tenantPropertyKey(index, "entry")
        if (property.hasExitDateError()) return tenantPropertyKey(index, "exit")
        property.expenses.forEachIndexed { expenseIndex, expense ->
            if (expense.hasAmountError()) return tenantExpenseKey(index, expenseIndex, "amount")
            if (expense.hasBeginDateError()) return tenantExpenseKey(index, expenseIndex, "begin")
            if (expense.hasEndDateError()) return tenantExpenseKey(index, expenseIndex, "end")
        }
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TenantFormScreen(
    state: TenantsUiState,
    onFormChange: (TenantForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
    onOpenLeases: (() -> Unit)?,
    onOpenProperties: (() -> Unit)?,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving && !state.deleting
    val leaseOptions = state.leases.filter { it.serverId != null }
    val propertyOptions = state.properties.filter { it.serverId != null }
    val occupiedLabel = stringResource(R.string.property_status_occupied)
    val vacantLabel = stringResource(R.string.property_status_vacant)
    val buildingNamesById = remember(state.buildings) {
        state.buildings.mapNotNull { b -> b.serverId?.let { it to b.name } }.toMap()
    }
    var propertyBuildingFilterId by rememberSaveable(state.editingLocalId) { mutableStateOf<Int?>(null) }
    var propertySearchQuery by rememberSaveable(state.editingLocalId) { mutableStateOf("") }
    val leaseDropdownOptions = leaseOptions.map { lease ->
        TenantDropdownOption(
            id = lease.serverId.toString(),
            label = lease.name,
        )
    }
    val sortedPropertyOptions = remember(propertyOptions, buildingNamesById) {
        propertyOptions.sortedWith(
            compareBy<Property>(
                { it.parentId?.let(buildingNamesById::get).orEmpty().lowercase() },
                { it.floor.orEmpty().lowercase() },
                { it.name.lowercase() },
            ),
        )
    }
    val propertyDropdownOptions = sortedPropertyOptions.map { property ->
        val buildingLabel = property.parentId?.let(buildingNamesById::get)
        val floorLabel = property.floor?.trim()?.takeIf { it.isNotEmpty() }?.let {
            stringResource(R.string.property_floor_short, it)
        }
        val statusLabel = if (property.status == Property.STATUS_OCCUPIED) occupiedLabel else vacantLabel
        TenantDropdownOption(
            id = property.serverId.toString(),
            label = property.name,
            supporting = listOfNotNull(buildingLabel, floorLabel, statusLabel).joinToString(" · "),
        )
    }
    val filteredPropertyOptions = remember(
        sortedPropertyOptions,
        propertyDropdownOptions,
        propertyBuildingFilterId,
        propertySearchQuery,
        buildingNamesById,
    ) {
        val needle = propertySearchQuery.trim()
        sortedPropertyOptions.zip(propertyDropdownOptions)
            .filter { (prop, option) ->
                val matchesBuilding = propertyBuildingFilterId == null ||
                    prop.parentId == propertyBuildingFilterId ||
                    prop.serverId == propertyBuildingFilterId
                val matchesQuery = needle.isEmpty() ||
                    option.label.contains(needle, ignoreCase = true) ||
                    option.supporting.orEmpty().contains(needle, ignoreCase = true) ||
                    prop.parentId?.let(buildingNamesById::get).orEmpty().contains(needle, ignoreCase = true)
                matchesBuilding && matchesQuery
            }
            .map { it.second }
    }
    val initialForm = remember(state.editingLocalId) { state.form }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val hasChanges = form != initialForm
    val defaultMask = TenantFormSection.entries.fold(0) { mask, section ->
        // why: al crear un inquilino nuevo el contacto principal debe estar visible sin expandir manualmente — #99
        val expanded = section.defaultExpanded ||
            (state.editingLocalId == null && section == TenantFormSection.CONTACTS)
        if (expanded) mask or (1 shl section.ordinal) else mask
    }
    var expandedMask by rememberSaveable(state.editingLocalId) { mutableStateOf(defaultMask) }
    val errorScroller = remember { FormErrorScroller() }
    fun sectionExpanded(section: TenantFormSection): Boolean = expandedMask and (1 shl section.ordinal) != 0
    fun toggleSection(section: TenantFormSection) {
        expandedMask = expandedMask xor (1 shl section.ordinal)
    }
    fun expandSection(section: TenantFormSection) {
        expandedMask = expandedMask or (1 shl section.ordinal)
    }
    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(enabled = true) {
        if (!state.saving && !state.deleting) requestBack()
    }
    val contactErrorIndices = if (state.contactsError) form.contactNameErrorIndices() else emptySet()
    val propertyIdErrorIndices = if (state.propertiesError) form.propertyIdErrorIndices() else emptySet()
    val firstError: Pair<TenantFormSection, String>? = when {
        state.nameError -> TenantFormSection.PERSONAL to KEY_TENANT_NAME
        state.capitalError -> TenantFormSection.PERSONAL to KEY_TENANT_CAPITAL
        state.datesError -> TenantFormSection.DATES to KEY_TENANT_BEGIN_DATE
        state.leaseError -> TenantFormSection.LEASE to KEY_TENANT_LEASE_ID
        state.vatRatioError -> TenantFormSection.BILLING to KEY_TENANT_VAT_RATIO
        state.discountError -> TenantFormSection.BILLING to KEY_TENANT_DISCOUNT
        state.expectedDepositError -> TenantFormSection.BILLING to KEY_TENANT_DEPOSIT
        state.contactsError -> {
            val index = contactErrorIndices.minOrNull()
            TenantFormSection.CONTACTS to
                (index?.let { tenantContactKey(it, "name") } ?: KEY_TENANT_CONTACT_ADD)
        }
        state.propertiesError -> {
            val index = propertyIdErrorIndices.minOrNull()
            if (index != null) {
                TenantFormSection.PROPERTIES to tenantPropertyKey(index, "id")
            } else {
                TenantFormSection.PROPERTIES to KEY_TENANT_PROPERTY_ADD
            }
        }
        state.propertyRentError -> {
            val key = firstPropertyRentError(form)
            TenantFormSection.PROPERTIES to (key ?: KEY_TENANT_PROPERTY_ADD)
        }
        else -> null
    }
    LaunchedEffect(firstError) {
        val target = firstError ?: return@LaunchedEffect
        expandSection(target.first)
        errorScroller.scrollTo(target.second)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = requestBack, enabled = !state.saving) {
                Text(stringResource(R.string.tenant_back))
            }
            Text(
                text = stringResource(if (state.editingLocalId == null) R.string.tenant_new else R.string.tenant_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        state.duplicateWarning?.let { warning ->
            DuplicateWarningBanner(
                warning = warning,
                resourceKind = DuplicateResourceKind.TENANT,
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_personal),
            expanded = sectionExpanded(TenantFormSection.PERSONAL),
            onToggle = { toggleSection(TenantFormSection.PERSONAL) },
            hasError = state.nameError || (form.isCompany && state.capitalError),
        ) {
            TenantField(
                value = form.name,
                label = stringResource(R.string.tenant_name),
                enabled = enabled,
                imeAction = ImeAction.Next,
                error = if (state.nameError) stringResource(R.string.tenant_error_name) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_NAME)),
            ) { onFormChange(form.copy(name = it)) }
            TenantField(
                value = form.reference,
                label = stringResource(R.string.tenant_reference),
                enabled = enabled,
                imeAction = if (form.isCompany) ImeAction.Next else ImeAction.Done,
            ) { onFormChange(form.copy(reference = it)) }
            LabeledCheckboxRow(
                label = stringResource(R.string.tenant_is_company),
                checked = form.isCompany,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.withCompany(it)) },
            )
            if (form.isCompany) {
                TenantField(
                    value = form.company,
                    label = stringResource(R.string.tenant_company),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(company = it)) }
                TenantField(
                    value = form.manager,
                    label = stringResource(R.string.tenant_manager),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(manager = it)) }
                TenantField(
                    value = form.legalForm,
                    label = stringResource(R.string.tenant_legal_form),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(legalForm = it)) }
                TenantField(
                    value = form.taxId,
                    label = stringResource(R.string.tenant_tax_id),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(taxId = it)) }
                TenantField(
                    value = form.capital,
                    label = stringResource(R.string.tenant_capital),
                    enabled = enabled,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                    error = if (state.capitalError) stringResource(R.string.tenant_error_capital) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_CAPITAL)),
                ) { onFormChange(form.copy(capital = it)) }
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_address),
            expanded = sectionExpanded(TenantFormSection.ADDRESS),
            onToggle = { toggleSection(TenantFormSection.ADDRESS) },
        ) {
            TenantField(
                value = form.street1,
                label = stringResource(R.string.tenant_street1),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(street1 = it)) }
            TenantField(
                value = form.street2,
                label = stringResource(R.string.tenant_street2),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(street2 = it)) }
            TenantField(
                value = form.zipCode,
                label = stringResource(R.string.tenant_zip),
                enabled = enabled,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(zipCode = it)) }
            TenantField(
                value = form.city,
                label = stringResource(R.string.tenant_city),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(city = it)) }
            TenantField(
                value = form.state,
                label = stringResource(R.string.tenant_state),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(state = it)) }
            TenantField(
                value = form.country,
                label = stringResource(R.string.tenant_country),
                enabled = enabled,
                imeAction = ImeAction.Done,
            ) { onFormChange(form.copy(country = it)) }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_dates),
            expanded = sectionExpanded(TenantFormSection.DATES),
            onToggle = { toggleSection(TenantFormSection.DATES) },
            hasError = state.datesError,
        ) {
            DatePickerField(
                value = form.beginDate,
                label = stringResource(R.string.tenant_begin_date),
                enabled = enabled,
                error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_BEGIN_DATE)),
                onChange = { onFormChange(form.copy(beginDate = it)) },
            )
            DatePickerField(
                value = form.endDate,
                label = stringResource(R.string.tenant_end_date),
                enabled = enabled,
                error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
                onChange = { onFormChange(form.copy(endDate = it)) },
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_lease),
            expanded = sectionExpanded(TenantFormSection.LEASE),
            onToggle = { toggleSection(TenantFormSection.LEASE) },
            hasError = state.leaseError,
        ) {
            if (leaseOptions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_LEASE_ID)),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.leaseError) {
                        ErrorText(stringResource(R.string.tenant_error_lease))
                    }
                    MutedText(stringResource(R.string.leases_empty_no_data))
                    if (onOpenLeases != null) {
                        OutlinedButton(onClick = onOpenLeases, enabled = enabled) {
                            Text(stringResource(R.string.tenant_go_to_leases))
                        }
                    }
                }
            } else {
                TenantDropdownField(
                    label = stringResource(R.string.tenant_lease),
                    selectedId = form.leaseId,
                    selectedFallback = if (form.leaseId.isBlank()) {
                        ""
                    } else {
                        stringResource(R.string.tenant_lease_unknown)
                    },
                    options = leaseDropdownOptions,
                    enabled = enabled,
                    error = if (state.leaseError) stringResource(R.string.tenant_error_lease) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_LEASE_ID)),
                    onSelect = { id ->
                        leaseOptions.firstOrNull { it.serverId.toString() == id }?.let { lease ->
                            onFormChange(form.withLeaseSelection(lease))
                        }
                    },
                )
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_billing),
            expanded = sectionExpanded(TenantFormSection.BILLING),
            onToggle = { toggleSection(TenantFormSection.BILLING) },
            hasError = state.vatRatioError || state.discountError || state.expectedDepositError,
        ) {
            LabeledCheckboxRow(
                label = stringResource(R.string.tenant_is_vat),
                checked = form.isVat,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.withVat(it)) },
            )
            if (form.isVat) {
                TenantField(
                    value = form.vatRatio,
                    label = stringResource(R.string.tenant_vat_ratio),
                    enabled = enabled,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                    helperText = stringResource(R.string.tenant_vat_ratio_helper),
                    error = if (state.vatRatioError) stringResource(R.string.tenant_error_vat) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_VAT_RATIO)),
                ) { onFormChange(form.copy(vatRatio = it)) }
            }
            TenantField(
                value = form.discount,
                label = stringResource(R.string.tenant_discount),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
                helperText = stringResource(R.string.tenant_discount_helper),
                error = if (state.discountError) stringResource(R.string.tenant_error_discount) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_DISCOUNT)),
            ) { onFormChange(form.copy(discount = it)) }
            TenantField(
                value = form.expectedSecurityDeposit,
                label = stringResource(R.string.tenant_expected_deposit),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
                helperText = stringResource(R.string.tenant_expected_deposit_helper),
                error = if (state.expectedDepositError) {
                    stringResource(R.string.tenant_error_deposit)
                } else {
                    null
                },
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_DEPOSIT)),
            ) { onFormChange(form.copy(expectedSecurityDeposit = it)) }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_contacts),
            expanded = sectionExpanded(TenantFormSection.CONTACTS),
            onToggle = { toggleSection(TenantFormSection.CONTACTS) },
            hasError = state.contactsError,
        ) {
            if (state.contactsError) {
                ErrorText(stringResource(R.string.tenant_error_contacts))
            }
            form.contacts.forEachIndexed { index, contact ->
                val nameError = state.contactsError && contact.hasNameError()
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TenantField(
                            value = contact.name,
                            label = stringResource(R.string.tenant_contact_name),
                            enabled = enabled,
                            imeAction = ImeAction.Next,
                            error = if (nameError) stringResource(R.string.tenant_error_contact_name) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantContactKey(index, "name")),
                            ),
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(name = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.email,
                            label = stringResource(R.string.tenant_contact_email),
                            enabled = enabled,
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(email = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.phone1,
                            label = stringResource(R.string.tenant_contact_phone1),
                            enabled = enabled,
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Next,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(phone1 = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.phone2,
                            label = stringResource(R.string.tenant_contact_phone2),
                            enabled = enabled,
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(phone2 = value) else item
                                    },
                                ),
                            )
                        }
                        TextButton(
                            enabled = enabled,
                            onClick = {
                                onFormChange(
                                    form.copy(contacts = form.contacts.filterIndexed { i, _ -> i != index }),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_contact_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            TextButton(
                enabled = enabled,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_CONTACT_ADD)),
                onClick = { onFormChange(form.copy(contacts = form.contacts + TenantContactForm())) },
            ) {
                Text(stringResource(R.string.tenant_contact_add))
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_properties),
            expanded = sectionExpanded(TenantFormSection.PROPERTIES),
            onToggle = { toggleSection(TenantFormSection.PROPERTIES) },
            hasError = state.propertiesError || state.propertyRentError,
        ) {
            if (state.propertiesError) {
                ErrorText(stringResource(R.string.tenant_error_properties))
            }
            if (state.propertyRentError) {
                ErrorText(stringResource(R.string.tenant_error_property_rent))
            }
            if (propertyOptions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_PROPERTY_ADD)),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MutedText(stringResource(R.string.tenant_property_unavailable))
                    if (onOpenProperties != null) {
                        OutlinedButton(onClick = onOpenProperties, enabled = enabled) {
                            Text(stringResource(R.string.tenant_go_to_properties))
                        }
                    }
                }
            } else {
                if (state.buildings.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = propertyBuildingFilterId == null,
                            onClick = { propertyBuildingFilterId = null },
                            label = { Text(stringResource(R.string.properties_building_all)) },
                        )
                        state.buildings.forEach { building ->
                            val buildingId = building.serverId ?: return@forEach
                            FilterChip(
                                selected = propertyBuildingFilterId == buildingId,
                                onClick = { propertyBuildingFilterId = buildingId },
                                label = { Text(building.name) },
                            )
                        }
                    }
                }
                if (propertyOptions.size > 4 || state.buildings.isNotEmpty()) {
                    OutlinedTextField(
                        value = propertySearchQuery,
                        onValueChange = { propertySearchQuery = it },
                        label = { Text(stringResource(R.string.tenant_property_filter_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            form.properties.forEachIndexed { index, property ->
                val idError = state.propertiesError && property.hasIdError()
                val rentError = state.propertyRentError && property.hasRentValueError()
                val entryError = state.propertyRentError && property.hasEntryDateError()
                val exitError = state.propertyRentError && property.hasExitDateError()
                val selectedPropertyName = property.propertyId.toIntOrNull()?.let { id ->
                    state.properties.firstOrNull { it.serverId == id }?.name
                } ?: if (property.propertyId.isBlank()) {
                    ""
                } else {
                    stringResource(R.string.tenant_property_label, property.propertyId.toIntOrNull() ?: 0)
                }
                val optionsForRow = remember(filteredPropertyOptions, propertyDropdownOptions, property.propertyId) {
                    val selectedOption = propertyDropdownOptions.firstOrNull { it.id == property.propertyId }
                    if (selectedOption != null && filteredPropertyOptions.none { it.id == selectedOption.id }) {
                        listOf(selectedOption) + filteredPropertyOptions
                    } else {
                        filteredPropertyOptions
                    }
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TenantDropdownField(
                            label = stringResource(R.string.tenant_property_select),
                            selectedId = property.propertyId,
                            selectedFallback = selectedPropertyName,
                            options = optionsForRow,
                            enabled = enabled && propertyOptions.isNotEmpty(),
                            error = if (idError) stringResource(R.string.tenant_error_property_select) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "id")),
                            ),
                            onSelect = { id ->
                                propertyOptions.firstOrNull { it.serverId.toString() == id }?.let { option ->
                                    onFormChange(form.withPropertySelection(index, option))
                                }
                            },
                        )
                        TenantField(
                            value = property.rent,
                            label = stringResource(R.string.tenant_property_rent),
                            enabled = enabled,
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                            error = if (rentError) stringResource(R.string.tenant_error_property_rent) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "rent")),
                            ),
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    properties = form.properties.mapIndexed { i, item ->
                                        if (i == index) item.copy(rent = value) else item
                                    },
                                ),
                            )
                        }
                        DatePickerField(
                            value = property.entryDate,
                            label = stringResource(R.string.tenant_property_entry_date),
                            enabled = enabled,
                            clearable = true,
                            error = if (entryError) stringResource(R.string.tenant_error_date) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "entry")),
                            ),
                            onChange = { value ->
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(entryDate = value) else item
                                        },
                                    ),
                                )
                            },
                        )
                        DatePickerField(
                            value = property.exitDate,
                            label = stringResource(R.string.tenant_property_exit_date),
                            enabled = enabled,
                            clearable = true,
                            error = if (exitError) stringResource(R.string.tenant_error_date) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "exit")),
                            ),
                            onChange = { value ->
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(exitDate = value) else item
                                        },
                                    ),
                                )
                            },
                        )
                        Text(
                            stringResource(R.string.tenant_property_expenses),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        property.expenses.forEachIndexed { expenseIndex, expense ->
                            val amountError = state.propertyRentError && expense.hasAmountError()
                            val beginError = state.propertyRentError && expense.hasBeginDateError()
                            val endError = state.propertyRentError && expense.hasEndDateError()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TenantField(
                                    value = expense.title,
                                    label = stringResource(R.string.tenant_expense_title),
                                    enabled = enabled,
                                    imeAction = ImeAction.Next,
                                ) { v ->
                                    onFormChange(
                                        form.copy(
                                            properties = form.properties.mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(
                                                        expenses = item.expenses.mapIndexed { j, row ->
                                                            if (j == expenseIndex) row.copy(title = v) else row
                                                        },
                                                    )
                                                } else {
                                                    item
                                                }
                                            },
                                        ),
                                    )
                                }
                                TenantField(
                                    value = expense.amount,
                                    label = stringResource(R.string.tenant_expense_amount),
                                    enabled = enabled,
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next,
                                    helperText = stringResource(R.string.tenant_expense_amount_helper),
                                    error = if (amountError) {
                                        stringResource(R.string.tenant_error_property_rent)
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "amount")),
                                    ),
                                ) { v ->
                                    onFormChange(
                                        form.copy(
                                            properties = form.properties.mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(
                                                        expenses = item.expenses.mapIndexed { j, row ->
                                                            if (j == expenseIndex) row.copy(amount = v) else row
                                                        },
                                                    )
                                                } else {
                                                    item
                                                }
                                            },
                                        ),
                                    )
                                }
                                DatePickerField(
                                    value = expense.beginDate,
                                    label = stringResource(R.string.tenant_expense_begin_date),
                                    enabled = enabled,
                                    clearable = true,
                                    error = if (beginError) stringResource(R.string.tenant_error_date) else null,
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "begin")),
                                    ),
                                    onChange = { v ->
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.mapIndexed { j, row ->
                                                                if (j == expenseIndex) row.copy(beginDate = v) else row
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                )
                                DatePickerField(
                                    value = expense.endDate,
                                    label = stringResource(R.string.tenant_expense_end_date),
                                    enabled = enabled,
                                    clearable = true,
                                    error = if (endError) stringResource(R.string.tenant_error_date) else null,
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "end")),
                                    ),
                                    onChange = { v ->
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.mapIndexed { j, row ->
                                                                if (j == expenseIndex) row.copy(endDate = v) else row
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                )
                                TextButton(
                                    enabled = enabled,
                                    onClick = {
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.filterIndexed { j, _ ->
                                                                j != expenseIndex
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                ) {
                                    Text(
                                        stringResource(R.string.tenant_expense_remove),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        TextButton(
                            enabled = enabled,
                            onClick = {
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(expenses = item.expenses + ExpenseForm()) else item
                                        },
                                    ),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_expense_add))
                        }
                        TextButton(
                            enabled = enabled,
                            onClick = {
                                onFormChange(
                                    form.copy(properties = form.properties.filterIndexed { i, _ -> i != index }),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_property_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (propertyOptions.isNotEmpty()) {
                TextButton(
                    enabled = enabled,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_PROPERTY_ADD)),
                    onClick = { onFormChange(form.addProperty(propertyOptions.firstOrNull())) },
                ) {
                    Text(stringResource(R.string.tenant_property_add))
                }
            }
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearError) { Text(stringResource(R.string.tenant_cancel)) }
            }
        }
        if (state.canWrite) {
            Button(
                onClick = onSubmit,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        when {
                            state.saving -> R.string.tenant_saving
                            state.duplicateWarning != null -> R.string.duplicate_warning_save_anyway
                            else -> R.string.tenant_save
                        },
                    ),
                )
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
                        onBack()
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
private fun propertyName(propertyId: Int, properties: List<Property>): String =
    properties.firstOrNull { it.serverId == propertyId }?.name
        ?: stringResource(R.string.tenant_property_label, propertyId)

private data class TenantDropdownOption(
    val id: String,
    val label: String,
    val supporting: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TenantDropdownField(
    label: String,
    selectedId: String,
    selectedFallback: String,
    options: List<TenantDropdownOption>,
    enabled: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.id == selectedId }
    val displayValue = selected?.let { option ->
        listOfNotNull(option.label, option.supporting).joinToString(" · ")
    } ?: selectedFallback
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = displayValue,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(option.label)
                            option.supporting?.let { supporting ->
                                Text(
                                    text = supporting,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.id)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun MutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorText(text: String) {
    Text(text = text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    actions: List<ContactAction> = emptyList(),
) {
    if (value.isBlank()) return
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
        ContactActionsRow(actions = actions, value = value)
    }
}

@Composable
internal fun TenantField(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    helperText: String? = null,
    error: String? = null,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: helperText)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = { focusManager.moveFocus(FocusDirection.Next) },
            onDone = { focusManager.clearFocus() },
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
