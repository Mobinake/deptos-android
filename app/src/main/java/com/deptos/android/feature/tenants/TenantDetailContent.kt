package com.deptos.android.feature.tenants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.core.pdf.PdfExportFiles
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.feature.emails.SendEmailDialog
import com.deptos.android.ui.ContactActionsRow
import com.deptos.android.ui.DeleteCheckDialog
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.copyActions
import com.deptos.android.ui.emailActions
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.phoneActions
import com.deptos.android.ui.theme.tabular

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TenantDetailScreen(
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
    onEmailKindChange: (EmailKind) -> Unit,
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
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onBack,
                enabled = !state.deleting && !state.renewing && !state.terminating,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(R.string.tenant_detail),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onClearError,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.tenant_cancel))
                }
            }
        }
        if (tenant == null) {
            Text(
                text = stringResource(R.string.tenant_not_found),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // Hero Summary Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tenant.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TenantStatusPill(status = tenant.status)
                    }
                    tenant.reference?.takeIf { it.isNotBlank() }?.let { ref ->
                        TenantDetailRow(
                            label = stringResource(R.string.tenant_reference),
                            value = ref,
                            actions = copyActions(ref),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = stringResource(R.string.tenant_detail_summary_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TenantDetailRow(
                        label = stringResource(R.string.tenant_lease),
                        value = leaseNameForId(tenant.leaseId.toString(), state.leases)
                            ?: stringResource(R.string.tenant_lease_unknown),
                    )
                    TenantDetailRow(
                        label = stringResource(R.string.tenant_section_dates),
                        value = "${formatDisplayDate(tenant.beginDate)} → ${formatDisplayDate(tenant.endDate)}",
                        tabular = true,
                    )
                    tenant.terminationDate?.takeIf { it.isNotBlank() }?.let { termDate ->
                        TenantDetailRow(
                            label = stringResource(R.string.tenant_termination_date),
                            value = formatDisplayDate(termDate),
                            tabular = true,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            TenantDetailRow(
                                label = stringResource(R.string.tenant_renewal_count),
                                value = tenant.renewalCount.toString(),
                                tabular = true,
                            )
                        }
                        tenant.lastRenewedAt?.takeIf { it.isNotBlank() }?.let { lastRenewed ->
                            Column(modifier = Modifier.weight(1f)) {
                                TenantDetailRow(
                                    label = stringResource(R.string.tenant_last_renewed),
                                    value = formatDisplayDate(lastRenewed),
                                    tabular = true,
                                )
                            }
                        }
                    }
                    val addressText = listOfNotNull(
                        tenant.street1,
                        tenant.street2,
                        tenant.zipCode,
                        tenant.city,
                        tenant.state,
                        tenant.country,
                    ).filter { it.isNotBlank() }.joinToString(", ")
                    val hasExtraIdentity = listOfNotNull(
                        tenant.company,
                        tenant.manager,
                        tenant.legalForm,
                        tenant.taxId,
                        tenant.capital,
                        addressText.takeIf { it.isNotBlank() },
                    ).any { it.isNotBlank() }
                    if (hasExtraIdentity) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TenantDetailRow(stringResource(R.string.tenant_company), tenant.company.orEmpty())
                        TenantDetailRow(stringResource(R.string.tenant_manager), tenant.manager.orEmpty())
                        TenantDetailRow(stringResource(R.string.tenant_legal_form), tenant.legalForm.orEmpty())
                        TenantDetailRow(
                            label = stringResource(R.string.tenant_tax_id),
                            value = tenant.taxId.orEmpty(),
                            actions = copyActions(tenant.taxId.orEmpty()),
                        )
                        tenant.capital?.takeIf { it.isNotBlank() }?.let { cap ->
                            TenantDetailRow(
                                label = stringResource(R.string.tenant_capital),
                                value = MoneyFormat.format(MoneyFormat.parse(cap), state.currencySymbol),
                                tabular = true,
                            )
                        }
                        TenantDetailRow(stringResource(R.string.tenant_section_address), addressText)
                    }
                    if (tenant.syncStatus != com.deptos.android.domain.model.SyncStatus.SYNCED) {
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
                    }
                }
            }

            // Financial Summary Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tenant_detail_financial_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TenantMetricRow(
                        label = stringResource(R.string.tenant_deposit_balance),
                        value = MoneyFormat.format(MoneyFormat.parse(tenant.depositBalance), state.currencySymbol),
                        bold = true,
                        accent = true,
                    )
                    tenant.expectedSecurityDeposit?.takeIf { it.isNotBlank() }?.let { expected ->
                        TenantMetricRow(
                            label = stringResource(R.string.tenant_expected_deposit),
                            value = MoneyFormat.format(MoneyFormat.parse(expected), state.currencySymbol),
                        )
                    }
                    TenantMetricRow(
                        label = stringResource(R.string.tenant_discount),
                        value = MoneyFormat.format(MoneyFormat.parse(tenant.discount), state.currencySymbol),
                    )
                    TenantMetricRow(
                        label = stringResource(R.string.tenant_is_vat),
                        value = if (tenant.isVat) "${tenant.vatRatio}%" else "—",
                    )
                }
            }

            // Quick Actions Grid
            val tenantServerId = tenant.serverId
            val hasQuickActions = (tenantServerId != null && (onOpenRents != null || onOpenDocuments != null || onOpenEmails != null)) ||
                true // PDF summary is always available
            if (hasQuickActions) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.tenant_detail_quick_actions_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (tenantServerId != null && onOpenRents != null) {
                            AssistChip(
                                onClick = { onOpenRents(tenantServerId) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_payments),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = { Text(stringResource(R.string.tenant_view_rents)) },
                            )
                        }
                        if (tenantServerId != null && onOpenDocuments != null) {
                            AssistChip(
                                onClick = { onOpenDocuments(tenantServerId, tenant.name) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_contract),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = { Text(stringResource(R.string.tenant_open_documents)) },
                            )
                        }
                        if (tenantServerId != null && onOpenEmails != null) {
                            AssistChip(
                                onClick = { onOpenEmails(tenantServerId, tenant.name) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Email,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = { Text(stringResource(R.string.tenant_open_emails)) },
                            )
                        }
                        AssistChip(
                            onClick = onGenerateContractSummary,
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_download),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            label = { Text(stringResource(R.string.tenant_generate_contract_summary)) },
                        )
                        if (state.canWriteDocuments) {
                            AssistChip(
                                onClick = { onOpenEmailDialog(tenant) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Email,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = { Text(stringResource(R.string.tenant_send_email)) },
                            )
                        }
                    }
                }
            }

            // Contacts
            TenantSectionTitle(stringResource(R.string.tenant_section_contacts))
            if (tenant.contacts.isEmpty()) {
                TenantMutedText(stringResource(R.string.tenant_contacts_empty))
            } else {
                tenant.contacts.forEach { contact ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = contact.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            contact.email?.takeIf { it.isNotBlank() }?.let { email ->
                                Text(email, style = MaterialTheme.typography.bodySmall)
                                ContactActionsRow(actions = emailActions(email), value = email)
                            }
                            listOfNotNull(contact.phone1, contact.phone2)
                                .filter { it.isNotBlank() }
                                .forEach { phone ->
                                    Text(phone, style = MaterialTheme.typography.bodySmall.tabular())
                                    ContactActionsRow(actions = phoneActions(phone), value = phone)
                                }
                        }
                    }
                }
            }

            // Properties & Expenses
            TenantSectionTitle(stringResource(R.string.tenant_section_properties))
            if (tenant.properties.isEmpty()) {
                TenantMutedText(stringResource(R.string.tenant_properties_empty))
            } else {
                tenant.properties.forEach { property ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = propertyName(property.propertyId, state.properties),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            TenantMetricRow(
                                label = stringResource(R.string.tenant_property_rent),
                                value = MoneyFormat.format(
                                    MoneyFormat.parse(property.rent),
                                    state.currencySymbol,
                                ),
                                bold = true,
                            )
                            property.entryDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_entry_date)}: ${formatDisplayDate(it)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            property.exitDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_exit_date)}: ${formatDisplayDate(it)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Deposits
            TenantSectionTitle(stringResource(R.string.tenant_section_deposits))
            if (tenant.deposits.isEmpty()) {
                TenantMutedText(stringResource(R.string.tenant_deposits_empty))
            } else {
                tenant.deposits.forEach { deposit ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TenantMetricRow(
                                label = deposit.kind.label(),
                                value = MoneyFormat.format(
                                    MoneyFormat.parse(deposit.amount),
                                    state.currencySymbol,
                                ),
                                bold = true,
                            )
                            Text(
                                text = "${formatDisplayDate(deposit.date)} · ${
                                    deposit.paymentMethodLabel?.takeIf { it.isNotBlank() }
                                        ?: deposit.paymentType.label()
                                }",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            deposit.reference?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                                ContactActionsRow(actions = copyActions(it), value = it)
                            }
                        }
                    }
                }
            }

            // Bottom Actions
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
                    TenantMutedText(stringResource(R.string.tenant_terminated_actions_hint))
                }
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onEdit(tenant) },
                        enabled = actions.canEdit,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.tenant_edit))
                    }
                    if (tenant.status == TenantStatus.ACTIVE) {
                        Button(
                            onClick = { onRequestRenew(tenant.localId) },
                            enabled = actions.canRenew,
                            modifier = Modifier.heightIn(min = 48.dp),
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
                            modifier = Modifier.heightIn(min = 48.dp),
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
                            modifier = Modifier.heightIn(min = 48.dp),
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
                    TenantMutedText(stringResource(R.string.tenant_terminate_offline_hint))
                }
            } else {
                TenantMutedText(stringResource(R.string.tenant_actions_owner_only))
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
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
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
