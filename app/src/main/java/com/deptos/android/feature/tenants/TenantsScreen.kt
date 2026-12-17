package com.deptos.android.feature.tenants

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.ui.SyncStatusBadge
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun TenantsScreen(
    viewModel: TenantsViewModel = hiltViewModel(),
    onOpenRents: ((Int) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    when {
        state.formVisible -> {
            BackHandler(enabled = true) { viewModel.closeForm() }
            TenantFormScreen(
                state = state,
                onFormChange = viewModel::onFormChange,
                onSubmit = viewModel::submit,
                onBack = viewModel::closeForm,
                onClearError = viewModel::clearError,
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
                onDelete = viewModel::deleteTenant,
                onRetry = viewModel::retryConflict,
                onRequestRenew = viewModel::requestRenew,
                onConfirmRenew = viewModel::confirmRenew,
                onCancelRenew = viewModel::cancelRenew,
                onAddDeposit = viewModel::addDeposit,
                onDepositSaved = viewModel::consumeDepositSaved,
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
                onClearError = viewModel::clearError,
            )
        }
        else -> TenantListScreen(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onStatusChange = viewModel::onStatusFilterChange,
            onCreate = viewModel::openCreateForm,
            onOpen = viewModel::openDetail,
            onRetry = viewModel::retryConflict,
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
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: (String) -> Unit,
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
            Text(
                text = stringResource(R.string.tenants_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.tenants, key = { it.localId }) { tenant ->
                    TenantCard(
                        tenant = tenant,
                        canWrite = state.canWrite,
                        onClick = { onOpen(tenant.localId) },
                        onRetry = { onRetry(tenant.localId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TenantCard(
    tenant: Tenant,
    canWrite: Boolean,
    onClick: () -> Unit,
    onRetry: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = tenant.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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
                text = "${tenant.beginDate} → ${tenant.endDate}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (tenant.syncStatus != SyncStatus.SYNCED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SyncStatusBadge(tenant.syncStatus)
                    if (tenant.syncStatus == SyncStatus.FAILED_CONFLICT && canWrite) {
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.sync_retry)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TenantDetailScreen(
    state: TenantsUiState,
    onBack: () -> Unit,
    onEdit: (Tenant) -> Unit,
    onDelete: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRequestRenew: (String) -> Unit,
    onConfirmRenew: () -> Unit,
    onCancelRenew: () -> Unit,
    onAddDeposit: (String, SecurityDepositDraft) -> Unit,
    onDepositSaved: () -> Unit,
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
    onClearError: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var depositDialogVisible by rememberSaveable { mutableStateOf(false) }
    val tenant = state.detail
    LaunchedEffect(state.depositSaved) {
        if (state.depositSaved) {
            depositDialogVisible = false
            onDepositSaved()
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    text = stringResource(R.string.tenant_terminate_online_required),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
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
        if (tenant == null) {
            Text(
                text = stringResource(R.string.tenant_not_found),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(text = tenant.name, style = MaterialTheme.typography.headlineSmall)
            DetailRow(stringResource(R.string.tenant_status), tenant.status.label())
            DetailRow(stringResource(R.string.tenant_reference), tenant.reference.orEmpty())
            DetailRow(stringResource(R.string.tenant_lease), tenant.leaseId.toString())
            DetailRow(stringResource(R.string.tenant_company), tenant.company.orEmpty())
            DetailRow(stringResource(R.string.tenant_manager), tenant.manager.orEmpty())
            DetailRow(stringResource(R.string.tenant_legal_form), tenant.legalForm.orEmpty())
            DetailRow(stringResource(R.string.tenant_tax_id), tenant.taxId.orEmpty())
            DetailRow(stringResource(R.string.tenant_capital), tenant.capital.orEmpty())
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
            DetailRow(stringResource(R.string.tenant_begin_date), tenant.beginDate)
            DetailRow(stringResource(R.string.tenant_end_date), tenant.endDate)
            DetailRow(stringResource(R.string.tenant_termination_date), tenant.terminationDate.orEmpty())
            DetailRow(
                stringResource(R.string.tenant_is_vat),
                if (tenant.isVat) tenant.vatRatio else "—",
            )
            DetailRow(stringResource(R.string.tenant_discount), tenant.discount)
            DetailRow(stringResource(R.string.tenant_expected_deposit), tenant.expectedSecurityDeposit.orEmpty())
            DetailRow(stringResource(R.string.tenant_deposit_balance), tenant.depositBalance)
            DetailRow(stringResource(R.string.tenant_renewal_count), tenant.renewalCount.toString())
            DetailRow(stringResource(R.string.tenant_last_renewed), tenant.lastRenewedAt.orEmpty())
            SyncStatusBadge(tenant.syncStatus)
            if (tenant.syncStatus == SyncStatus.FAILED_CONFLICT && state.canWrite) {
                Button(onClick = { onRetry(tenant.localId) }) {
                    Text(stringResource(R.string.sync_retry))
                }
            }
            val tenantServerId = tenant.serverId
            if (tenantServerId != null && onOpenRents != null) {
                OutlinedButton(onClick = { onOpenRents(tenantServerId) }) {
                    Text(stringResource(R.string.tenant_view_rents))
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
                            listOfNotNull(contact.email, contact.phone1, contact.phone2)
                                .filter { it.isNotBlank() }
                                .forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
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
                                text = "${stringResource(R.string.tenant_property_rent)}: ${property.rent}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            property.entryDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_entry_date)}: $it",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            property.exitDate?.let {
                                Text(
                                    text = "${stringResource(R.string.tenant_property_exit_date)}: $it",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            property.expenses.forEach { expense ->
                                val dates = listOfNotNull(expense.beginDate, expense.endDate).joinToString(" → ")
                                Text(
                                    text = "${expense.title}: ${expense.amount}" +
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
                                text = "${deposit.kind.label()} · ${deposit.amount}",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${deposit.date} · ${deposit.paymentType.label()}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            deposit.reference?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (state.canWrite) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onEdit(tenant) },
                        enabled = !state.deleting && !state.renewing && !state.terminating,
                    ) {
                        Text(stringResource(R.string.tenant_edit))
                    }
                    Button(
                        onClick = { onRequestRenew(tenant.localId) },
                        enabled = !state.deleting && !state.renewing && !state.terminating,
                    ) {
                        Text(
                            stringResource(
                                if (state.renewing) R.string.tenant_renewing else R.string.tenant_renew,
                            ),
                        )
                    }
                    TextButton(
                        onClick = { depositDialogVisible = true },
                        enabled = !state.deleting && !state.renewing && !state.depositSaving && !state.terminating,
                    ) {
                        Text(stringResource(R.string.tenant_deposit_add))
                    }
                    if (tenant.status == TenantStatus.ACTIVE) {
                        OutlinedButton(
                            onClick = onOpenTerminateDialog,
                            enabled = state.isOnline && tenant.serverId != null &&
                                !state.deleting && !state.renewing && !state.terminating,
                        ) {
                            Text(
                                text = stringResource(
                                    if (state.terminating) R.string.tenant_terminating else R.string.tenant_terminate,
                                ),
                                color = if (state.isOnline && tenant.serverId != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = !state.deleting && !state.renewing && !state.terminating,
                    ) {
                        Text(
                            text = stringResource(R.string.tenant_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
    if (confirmDelete && tenant != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.tenant_delete)) },
            text = { Text(stringResource(R.string.tenant_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete(tenant.localId)
                    },
                ) {
                    Text(stringResource(R.string.tenant_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.tenant_cancel))
                }
            },
        )
    }
    if (state.pendingRenewLocalId != null) {
        AlertDialog(
            onDismissRequest = onCancelRenew,
            title = { Text(stringResource(R.string.tenant_renew)) },
            text = { Text(stringResource(R.string.tenant_renew_confirm)) },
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
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Text(
                            text = stringResource(R.string.tenant_terminate_online_required),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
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
                OutlinedTextField(
                    value = state.terminationDate,
                    onValueChange = onDateChange,
                    label = { Text(stringResource(R.string.tenant_terminate_date)) },
                    enabled = enabled,
                    singleLine = true,
                    isError = state.terminationDateError,
                    supportingText = if (state.terminationDateError) {
                        { Text(stringResource(R.string.tenant_terminate_date_error)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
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
                                        entry,
                                        released.exitDate,
                                    )
                                } ?: stringResource(R.string.tenant_settlement_exit_date, released.exitDate)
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

@Composable
private fun DepositDialog(
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (SecurityDepositDraft) -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf(SecurityDepositKind.ENTRY.wire) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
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
                TenantField(date, stringResource(R.string.tenant_deposit_date), true) { date = it }
                Text(stringResource(R.string.tenant_deposit_payment_type), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaymentType.entries.forEach { option ->
                        FilterChip(
                            selected = paymentType == option.wire,
                            onClick = { paymentType = option.wire },
                            label = { Text(option.label()) },
                        )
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
                        SecurityDepositDraft(
                            kind = SecurityDepositKind.fromWire(kind),
                            amount = amount.trim(),
                            date = date.trim(),
                            paymentType = PaymentType.fromWire(paymentType),
                            reference = reference.trim(),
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

@Composable
private fun TenantFormScreen(
    state: TenantsUiState,
    onFormChange: (TenantForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving && !state.deleting
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !state.saving) { Text(stringResource(R.string.tenant_back)) }
            Text(
                text = stringResource(if (state.editingLocalId == null) R.string.tenant_new else R.string.tenant_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        SectionTitle(stringResource(R.string.tenant_section_personal))
        TenantField(
            value = form.name,
            label = stringResource(R.string.tenant_name),
            enabled = enabled,
            error = if (state.nameError) stringResource(R.string.tenant_error_name) else null,
        ) { onFormChange(form.copy(name = it)) }
        TenantField(
            value = form.reference,
            label = stringResource(R.string.tenant_reference),
            enabled = enabled,
        ) { onFormChange(form.copy(reference = it)) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.toggleable(
                value = form.isCompany,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onFormChange(form.copy(isCompany = it)) },
            ),
        ) {
            Checkbox(
                checked = form.isCompany,
                onCheckedChange = null,
                enabled = enabled,
            )
            Text(stringResource(R.string.tenant_is_company))
        }
        TenantField(form.company, stringResource(R.string.tenant_company), enabled) {
            onFormChange(form.copy(company = it))
        }
        TenantField(form.manager, stringResource(R.string.tenant_manager), enabled) {
            onFormChange(form.copy(manager = it))
        }
        TenantField(form.legalForm, stringResource(R.string.tenant_legal_form), enabled) {
            onFormChange(form.copy(legalForm = it))
        }
        TenantField(form.taxId, stringResource(R.string.tenant_tax_id), enabled) {
            onFormChange(form.copy(taxId = it))
        }
        TenantField(
            value = form.capital,
            label = stringResource(R.string.tenant_capital),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.capitalError) stringResource(R.string.tenant_error_capital) else null,
        ) { onFormChange(form.copy(capital = it)) }

        SectionTitle(stringResource(R.string.tenant_section_address))
        TenantField(form.street1, stringResource(R.string.tenant_street1), enabled) {
            onFormChange(form.copy(street1 = it))
        }
        TenantField(form.street2, stringResource(R.string.tenant_street2), enabled) {
            onFormChange(form.copy(street2 = it))
        }
        TenantField(form.zipCode, stringResource(R.string.tenant_zip), enabled) {
            onFormChange(form.copy(zipCode = it))
        }
        TenantField(form.city, stringResource(R.string.tenant_city), enabled) {
            onFormChange(form.copy(city = it))
        }
        TenantField(form.state, stringResource(R.string.tenant_state), enabled) {
            onFormChange(form.copy(state = it))
        }
        TenantField(form.country, stringResource(R.string.tenant_country), enabled) {
            onFormChange(form.copy(country = it))
        }

        SectionTitle(stringResource(R.string.tenant_section_dates))
        TenantField(
            value = form.beginDate,
            label = stringResource(R.string.tenant_begin_date),
            enabled = enabled,
            error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
        ) { onFormChange(form.copy(beginDate = it)) }
        TenantField(
            value = form.endDate,
            label = stringResource(R.string.tenant_end_date),
            enabled = enabled,
            error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
        ) { onFormChange(form.copy(endDate = it)) }

        SectionTitle(stringResource(R.string.tenant_section_lease))
        TenantField(
            value = form.leaseId,
            label = stringResource(R.string.tenant_lease),
            enabled = enabled,
            keyboardType = KeyboardType.Number,
            error = if (state.leaseError) stringResource(R.string.tenant_error_lease) else null,
        ) { onFormChange(form.copy(leaseId = it)) }
        if (state.leases.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.leases.filter { it.serverId != null }.forEach { lease ->
                    val leaseServerId = lease.serverId?.toString().orEmpty()
                    FilterChip(
                        selected = form.leaseId == leaseServerId,
                        onClick = { onFormChange(form.copy(leaseId = leaseServerId)) },
                        label = { Text(lease.name) },
                        enabled = enabled,
                    )
                }
            }
        }

        SectionTitle(stringResource(R.string.tenant_section_billing))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.toggleable(
                value = form.isVat,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onFormChange(form.copy(isVat = it)) },
            ),
        ) {
            Checkbox(
                checked = form.isVat,
                onCheckedChange = null,
                enabled = enabled,
            )
            Text(stringResource(R.string.tenant_is_vat))
        }
        TenantField(
            value = form.vatRatio,
            label = stringResource(R.string.tenant_vat_ratio),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.vatRatioError) stringResource(R.string.tenant_error_vat) else null,
        ) { onFormChange(form.copy(vatRatio = it)) }
        TenantField(
            value = form.discount,
            label = stringResource(R.string.tenant_discount),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.discountError) stringResource(R.string.tenant_error_discount) else null,
        ) { onFormChange(form.copy(discount = it)) }
        TenantField(
            value = form.expectedSecurityDeposit,
            label = stringResource(R.string.tenant_expected_deposit),
            enabled = enabled,
            keyboardType = KeyboardType.Decimal,
            error = if (state.expectedDepositError) {
                stringResource(R.string.tenant_error_deposit)
            } else {
                null
            },
        ) { onFormChange(form.copy(expectedSecurityDeposit = it)) }

        SectionTitle(stringResource(R.string.tenant_section_contacts))
        if (state.contactsError) {
            ErrorText(stringResource(R.string.tenant_error_contacts))
        }
        form.contacts.forEachIndexed { index, contact ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TenantField(contact.name, stringResource(R.string.tenant_contact_name), enabled) { value ->
                        onFormChange(
                            form.copy(
                                contacts = form.contacts.mapIndexed { i, item ->
                                    if (i == index) item.copy(name = value) else item
                                },
                            ),
                        )
                    }
                    TenantField(contact.email, stringResource(R.string.tenant_contact_email), enabled) { value ->
                        onFormChange(
                            form.copy(
                                contacts = form.contacts.mapIndexed { i, item ->
                                    if (i == index) item.copy(email = value) else item
                                },
                            ),
                        )
                    }
                    TenantField(contact.phone1, stringResource(R.string.tenant_contact_phone1), enabled) { value ->
                        onFormChange(
                            form.copy(
                                contacts = form.contacts.mapIndexed { i, item ->
                                    if (i == index) item.copy(phone1 = value) else item
                                },
                            ),
                        )
                    }
                    TenantField(contact.phone2, stringResource(R.string.tenant_contact_phone2), enabled) { value ->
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
            onClick = { onFormChange(form.copy(contacts = form.contacts + TenantContactForm())) },
        ) {
            Text(stringResource(R.string.tenant_contact_add))
        }

        SectionTitle(stringResource(R.string.tenant_section_properties))
        if (state.propertiesError) {
            ErrorText(stringResource(R.string.tenant_error_properties))
        }
        if (state.propertyRentError) {
            ErrorText(stringResource(R.string.tenant_error_property_rent))
        }
        form.properties.forEachIndexed { index, property ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TenantField(
                        value = property.propertyId,
                        label = stringResource(R.string.tenant_property_select),
                        enabled = enabled,
                        keyboardType = KeyboardType.Number,
                    ) { value ->
                        onFormChange(
                            form.copy(
                                properties = form.properties.mapIndexed { i, item ->
                                    if (i == index) item.copy(propertyId = value) else item
                                },
                            ),
                        )
                    }
                    val available = state.properties.filter { it.serverId != null }
                    if (available.isEmpty()) {
                        MutedText(stringResource(R.string.tenant_property_unavailable))
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            available.forEach { option ->
                                val serverId = option.serverId.toString()
                                FilterChip(
                                    selected = property.propertyId == serverId,
                                    onClick = {
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) item.copy(propertyId = serverId) else item
                                                },
                                            ),
                                        )
                                    },
                                    label = { Text(option.name) },
                                    enabled = enabled,
                                )
                            }
                        }
                    }
                    TenantField(
                        value = property.rent,
                        label = stringResource(R.string.tenant_property_rent),
                        enabled = enabled,
                        keyboardType = KeyboardType.Decimal,
                    ) { value ->
                        onFormChange(
                            form.copy(
                                properties = form.properties.mapIndexed { i, item ->
                                    if (i == index) item.copy(rent = value) else item
                                },
                            ),
                        )
                    }
                    TenantField(
                        value = property.entryDate,
                        label = stringResource(R.string.tenant_property_entry_date),
                        enabled = enabled,
                    ) { value ->
                        onFormChange(
                            form.copy(
                                properties = form.properties.mapIndexed { i, item ->
                                    if (i == index) item.copy(entryDate = value) else item
                                },
                            ),
                        )
                    }
                    TenantField(
                        value = property.exitDate,
                        label = stringResource(R.string.tenant_property_exit_date),
                        enabled = enabled,
                    ) { value ->
                        onFormChange(
                            form.copy(
                                properties = form.properties.mapIndexed { i, item ->
                                    if (i == index) item.copy(exitDate = value) else item
                                },
                            ),
                        )
                    }
                    Text(
                        stringResource(R.string.tenant_property_expenses),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    property.expenses.forEachIndexed { expenseIndex, expense ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TenantField(expense.title, stringResource(R.string.tenant_expense_title), enabled) { v ->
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
                            TenantField(
                                value = expense.beginDate,
                                label = stringResource(R.string.tenant_expense_begin_date),
                                enabled = enabled,
                            ) { v ->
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
                            }
                            TenantField(
                                value = expense.endDate,
                                label = stringResource(R.string.tenant_expense_end_date),
                                enabled = enabled,
                            ) { v ->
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
                            }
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
        TextButton(
            enabled = enabled,
            onClick = {
                val preselect = state.properties.firstOrNull { it.serverId != null }?.serverId?.toString().orEmpty()
                onFormChange(
                    form.copy(properties = form.properties + TenantPropertyForm(propertyId = preselect)),
                )
            },
        ) {
            Text(stringResource(R.string.tenant_property_add))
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
                Text(stringResource(if (state.saving) R.string.tenant_saving else R.string.tenant_save))
            }
        }
    }
}

@Composable
private fun propertyName(propertyId: Int, properties: List<Property>): String =
    properties.firstOrNull { it.serverId == propertyId }?.name
        ?: stringResource(R.string.tenant_property_label, propertyId)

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
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TenantField(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    error: String? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}
