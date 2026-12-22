package com.deptos.android.feature.tenants

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.ui.DatePickerField
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

@Composable
internal fun TerminateTenantDialog(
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
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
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
                    textStyle = MaterialTheme.typography.bodyLarge.tabular(),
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
internal fun TerminationSettlementDialog(
    result: TenantTerminationResult,
    currencySymbol: String,
    onDismiss: () -> Unit,
) {
    val settlement = result.settlement
    val extended = DeptosExtendedTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tenant_settlement_title)) },
        text = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettlementRow(
                    label = stringResource(R.string.tenant_settlement_termination_date),
                    value = formatDisplayDate(settlement.terminationDate),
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
                    TenantDetailRow(stringResource(R.string.tenant_settlement_notes), notes)
                }
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.tenant_settlement_released_properties),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (result.releasedProperties.isEmpty()) {
                    TenantMutedText(stringResource(R.string.tenant_settlement_released_empty))
                } else {
                    result.releasedProperties.forEach { released ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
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
                                    val occupied = released.status == Property.STATUS_OCCUPIED
                                    val statusLabel = stringResource(
                                        if (occupied) {
                                            R.string.property_status_occupied
                                        } else {
                                            R.string.property_status_vacant
                                        },
                                    )
                                    Surface(
                                        color = if (occupied) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            extended.successContainer
                                        },
                                        contentColor = if (occupied) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            extended.onSuccessContainer
                                        },
                                        shape = CircleShape,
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
                                    style = MaterialTheme.typography.bodySmall.tabular(),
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
internal fun SettlementRow(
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
            style = MaterialTheme.typography.bodySmall.tabular(),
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
internal fun DepositDialog(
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
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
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
