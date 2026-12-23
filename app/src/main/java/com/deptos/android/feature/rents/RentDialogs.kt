package com.deptos.android.feature.rents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.ui.DatePickerField
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import java.math.BigDecimal

internal fun isPaymentMethodSelected(state: RentsUiState, method: PaymentMethod): Boolean =
    if (method.isStandard) {
        state.paymentMethod == null && state.paymentType == PaymentType.fromWire(method.code)
    } else {
        state.paymentMethod == method.code
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordPaymentSheet(
    state: RentsUiState,
    remaining: BigDecimal,
    onDismiss: () -> Unit,
    onAmountChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onTypeChange: (PaymentType) -> Unit,
    onPaymentMethodSelect: (String) -> Unit,
    onOpenNewPaymentMethod: () -> Unit,
    onCloseNewPaymentMethod: () -> Unit,
    onNewPaymentMethodNameChange: (String) -> Unit,
    onConfirmNewPaymentMethod: () -> Unit,
    onReferenceChange: (String) -> Unit,
    onFillRemaining: () -> Unit,
    onConfirm: () -> Unit,
) {
    val enabled = !state.paymentSaving
    val focusManager = LocalFocusManager.current
    val saving by rememberUpdatedState(state.paymentSaving)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !saving || it != SheetValue.Hidden },
    )
    val extended = DeptosExtendedTheme.colors
    val hasCredit = remaining < BigDecimal.ZERO

    ModalBottomSheet(
        onDismissRequest = { if (!state.paymentSaving) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !state.paymentSaving),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.rent_record_payment),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = if (hasCredit) extended.successContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (hasCredit) extended.onSuccessContainer else MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            if (hasCredit) R.string.rents_summary_credit else R.string.rent_total_remaining,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = MoneyFormat.format(
                            if (hasCredit) remaining.abs() else remaining,
                            state.currencySymbol,
                        ),
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (!state.isOnline) {
                OfflineNoticeBanner(stringResource(R.string.rent_payment_online_required))
            }
            OutlinedTextField(
                value = state.paymentAmount,
                onValueChange = onAmountChange,
                label = { Text(stringResource(R.string.rent_payment_amount)) },
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                isError = state.paymentAmountError,
                supportingText = if (state.paymentAmountError) {
                    { Text(stringResource(R.string.rent_payment_error_amount)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Next) },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (remaining > BigDecimal.ZERO) {
                FilledTonalButton(
                    onClick = onFillRemaining,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.rent_payment_fill_remaining))
                }
            }
            DatePickerField(
                value = state.paymentDate,
                label = stringResource(R.string.rent_payment_date),
                enabled = enabled,
                error = if (state.paymentDateError) {
                    stringResource(R.string.rent_payment_error_date)
                } else {
                    null
                },
                onChange = onDateChange,
            )
            Text(
                text = stringResource(R.string.rent_payment_method),
                style = MaterialTheme.typography.labelLarge,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.paymentMethods.isEmpty()) {
                    PaymentType.entries.forEach { option ->
                        FilterChip(
                            selected = state.paymentMethod == null && state.paymentType == option,
                            onClick = { if (enabled) onTypeChange(option) },
                            enabled = enabled,
                            label = { Text(option.label()) },
                        )
                    }
                } else {
                    state.paymentMethods.forEach { method ->
                        FilterChip(
                            selected = isPaymentMethodSelected(state, method),
                            onClick = { if (enabled) onPaymentMethodSelect(method.code) },
                            enabled = enabled,
                            label = { Text(method.name) },
                        )
                    }
                    FilterChip(
                        selected = state.newPaymentMethodVisible,
                        onClick = {
                            if (!enabled) return@FilterChip
                            if (state.newPaymentMethodVisible) onCloseNewPaymentMethod() else onOpenNewPaymentMethod()
                        },
                        enabled = enabled,
                        label = { Text(stringResource(R.string.rent_payment_new_method)) },
                    )
                }
            }
            if (state.paymentMethods.isNotEmpty() && state.newPaymentMethodVisible) {
                OutlinedTextField(
                    value = state.newPaymentMethodName,
                    onValueChange = onNewPaymentMethodNameChange,
                    label = { Text(stringResource(R.string.rent_payment_new_method_name)) },
                    enabled = !state.creatingPaymentMethod && enabled,
                    singleLine = true,
                    isError = state.newPaymentMethodError,
                    supportingText = if (state.newPaymentMethodError) {
                        { Text(stringResource(R.string.rent_payment_new_method_error)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = onConfirmNewPaymentMethod,
                    enabled = enabled && !state.creatingPaymentMethod,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.rent_payment_new_method_create))
                }
            }
            OutlinedTextField(
                value = state.paymentReference,
                onValueChange = onReferenceChange,
                label = { Text(stringResource(R.string.rent_payment_reference)) },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() },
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
            Button(
                onClick = onConfirm,
                enabled = state.isOnline && !state.paymentSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (state.paymentSaving) R.string.rent_payment_saving else R.string.rent_payment_confirm,
                    ),
                )
            }
            TextButton(
                onClick = onDismiss,
                enabled = !state.paymentSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.rent_cancel))
            }
        }
    }
}

@Composable
internal fun RentAdjustmentsDialog(
    state: RentsUiState,
    onDismiss: () -> Unit,
    onAddDebt: () -> Unit,
    onRemoveDebt: (Int) -> Unit,
    onDebtDescriptionChange: (Int, String) -> Unit,
    onDebtAmountChange: (Int, String) -> Unit,
    onAddDiscount: () -> Unit,
    onRemoveDiscount: (Int) -> Unit,
    onDiscountDescriptionChange: (Int, String) -> Unit,
    onDiscountAmountChange: (Int, String) -> Unit,
    onConfirm: () -> Unit,
) {
    val enabled = !state.adjustmentsSaving
    val extended = DeptosExtendedTheme.colors

    AlertDialog(
        onDismissRequest = { if (!state.adjustmentsSaving) onDismiss() },
        title = { Text(stringResource(R.string.rent_adjustments_title)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!state.isOnline) {
                    OfflineNoticeBanner(stringResource(R.string.rent_adjustment_online_required))
                }
                AdjustmentSection(
                    title = stringResource(R.string.rent_adjustments_debts),
                    addLabel = stringResource(R.string.rent_adjustment_add_debt),
                    rows = state.adjustmentDebts,
                    enabled = enabled,
                    onAdd = onAddDebt,
                    onRemove = onRemoveDebt,
                    onDescriptionChange = onDebtDescriptionChange,
                    onAmountChange = onDebtAmountChange,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AdjustmentSection(
                    title = stringResource(R.string.rent_adjustments_discounts),
                    addLabel = stringResource(R.string.rent_adjustment_add_discount),
                    rows = state.adjustmentDiscounts,
                    enabled = enabled,
                    onAdd = onAddDiscount,
                    onRemove = onRemoveDiscount,
                    onDescriptionChange = onDiscountDescriptionChange,
                    onAmountChange = onDiscountAmountChange,
                )
                state.adjustmentPreview?.let { preview ->
                    val newHasCredit = preview.newRemaining < BigDecimal.ZERO
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.rent_adjustments_preview_title),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            BreakdownRow(
                                label = stringResource(R.string.rent_preview_total_current_label),
                                amount = MoneyFormat.format(preview.currentGrandTotal, state.currencySymbol),
                            )
                            BreakdownRow(
                                label = stringResource(R.string.rent_preview_total_new_label),
                                amount = MoneyFormat.format(preview.newGrandTotal, state.currencySymbol),
                                bold = true,
                            )
                            BreakdownRow(
                                label = stringResource(R.string.rent_preview_delta_label),
                                amount = MoneyFormat.format(preview.delta, state.currencySymbol),
                                bold = true,
                            )
                            BreakdownRow(
                                label = stringResource(
                                    if (newHasCredit) {
                                        R.string.rents_summary_credit
                                    } else {
                                        R.string.rent_preview_remaining_new_label
                                    },
                                ),
                                amount = MoneyFormat.format(
                                    if (newHasCredit) preview.newRemaining.abs() else preview.newRemaining,
                                    state.currencySymbol,
                                ),
                                bold = newHasCredit,
                                labelColor = if (newHasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
                                amountColor = if (newHasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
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
            TextButton(
                onClick = onConfirm,
                enabled = state.isOnline && !state.adjustmentsSaving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (state.adjustmentsSaving) {
                            R.string.rent_adjustment_saving
                        } else {
                            R.string.rent_adjustment_save
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.adjustmentsSaving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.rent_cancel))
            }
        },
    )
}

@Composable
private fun AdjustmentSection(
    title: String,
    addLabel: String,
    rows: List<RentAdjustmentRow>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onDescriptionChange: (Int, String) -> Unit,
    onAmountChange: (Int, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (rows.isEmpty()) {
            Text(
                text = stringResource(R.string.rent_adjustment_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            rows.forEachIndexed { index, row ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = row.description,
                            onValueChange = { onDescriptionChange(index, it) },
                            label = { Text(stringResource(R.string.rent_adjustment_description)) },
                            enabled = enabled,
                            singleLine = true,
                            isError = row.descriptionError,
                            supportingText = if (row.descriptionError) {
                                { Text(stringResource(R.string.rent_adjustment_error_description)) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = row.amount,
                            onValueChange = { onAmountChange(index, it) },
                            label = { Text(stringResource(R.string.rent_adjustment_amount)) },
                            enabled = enabled,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                            isError = row.amountError,
                            supportingText = if (row.amountError) {
                                { Text(stringResource(R.string.rent_adjustment_error_amount)) }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(
                            onClick = { onRemove(index) },
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.rent_adjustment_remove),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = onAdd,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(addLabel)
        }
    }
}
