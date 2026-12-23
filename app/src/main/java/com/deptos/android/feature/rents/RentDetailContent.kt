package com.deptos.android.feature.rents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.core.pdf.PdfExportFiles
import com.deptos.android.core.share.WhatsAppShare
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import java.math.BigDecimal
import java.time.YearMonth
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RentDetailScreen(
    state: RentsUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPreviousPeriod: () -> Unit,
    onOpenPaymentDialog: () -> Unit,
    onClosePaymentDialog: () -> Unit,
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
    onSubmitPayment: () -> Unit,
    onConsumeSaved: () -> Unit,
    onOpenAdjustmentsDialog: () -> Unit,
    onCloseAdjustmentsDialog: () -> Unit,
    onAddAdjustmentDebt: () -> Unit,
    onRemoveAdjustmentDebt: (Int) -> Unit,
    onDebtDescriptionChange: (Int, String) -> Unit,
    onDebtAmountChange: (Int, String) -> Unit,
    onAddAdjustmentDiscount: () -> Unit,
    onRemoveAdjustmentDiscount: (Int) -> Unit,
    onDiscountDescriptionChange: (Int, String) -> Unit,
    onDiscountAmountChange: (Int, String) -> Unit,
    onSubmitAdjustments: () -> Unit,
    onConsumeAdjustmentsSaved: () -> Unit,
    onOpenTenant: ((Int) -> Unit)? = null,
    onOpenProperty: ((Int) -> Unit)? = null,
    onGenerateRentNotice: () -> Unit,
    onGeneratePaymentReceipt: () -> Unit,
    onConsumeGeneratedPdf: () -> Unit,
    onOpenWhatsApp: () -> Unit,
    onConsumeWhatsAppUrl: () -> Unit,
    onClearError: () -> Unit,
) {
    val detail = state.detail
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val extended = DeptosExtendedTheme.colors
    val pdfShareFailed = stringResource(R.string.pdf_share_failed)
    val whatsAppUnavailable = stringResource(R.string.whatsapp_unavailable)
    val paymentSavedMessage = stringResource(R.string.rent_payment_saved)
    val adjustmentsSavedMessage = stringResource(R.string.rent_adjustments_saved)

    LaunchedEffect(state.generatedPdf) {
        state.generatedPdf?.let { file ->
            if (!PdfExportFiles.share(context, file)) snackbar?.showSnackbar(pdfShareFailed)
            onConsumeGeneratedPdf()
        }
    }
    LaunchedEffect(state.whatsAppUrl) {
        state.whatsAppUrl?.let { url ->
            if (!WhatsAppShare.open(context, url)) snackbar?.showSnackbar(whatsAppUnavailable)
            onConsumeWhatsAppUrl()
        }
    }
    LaunchedEffect(state.paymentSaved) {
        if (state.paymentSaved) {
            snackbar?.showSnackbar(paymentSavedMessage)
            onConsumeSaved()
        }
    }
    LaunchedEffect(state.adjustmentsSaved) {
        if (state.adjustmentsSaved) {
            snackbar?.showSnackbar(adjustmentsSavedMessage)
            onConsumeAdjustmentsSaved()
        }
    }

    PullToRefreshBox(
        isRefreshing = state.detailRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = !state.paymentSaving && !state.adjustmentsSaving,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.nav_back),
                    )
                }
                Text(
                    text = stringResource(R.string.rent_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.detailRefreshing,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.rent_refresh),
                    )
                }
            }

            if (!state.isOnline) {
                OfflineNoticeBanner(stringResource(R.string.rent_payment_online_required))
            }

            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = onClearError,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.rent_cancel))
                    }
                }
            }

            if (detail == null) {
                if (state.detailRefreshing) {
                    val loadingDescription = stringResource(R.string.loading_content_description)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.semantics { contentDescription = loadingDescription },
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.rent_not_found),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val hasCredit = detail.total.remaining < BigDecimal.ZERO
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = detail.tenantName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            RentStatusBadge(detail.status)
                        }
                        Text(
                            text = String.format(Locale.US, "%04d/%02d", detail.year, detail.month) +
                                " · " + stringResource(
                                    R.string.rents_period_range,
                                    formatDisplayDate(detail.periodStart),
                                    formatDisplayDate(detail.periodEnd),
                                ),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.rents_due_date, formatDisplayDate(detail.dueDate)),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TotalMetric(
                                label = stringResource(R.string.rent_total_grand),
                                value = MoneyFormat.format(detail.total.grandTotal, state.currencySymbol),
                                modifier = Modifier.weight(1f),
                            )
                            TotalMetric(
                                label = stringResource(R.string.rents_summary_paid),
                                value = MoneyFormat.format(detail.total.payment, state.currencySymbol),
                                valueColor = if (detail.total.payment > BigDecimal.ZERO) {
                                    extended.success
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TotalMetric(
                                label = stringResource(
                                    if (hasCredit) R.string.rents_summary_credit else R.string.rents_summary_remaining,
                                ),
                                value = MoneyFormat.format(
                                    if (hasCredit) detail.total.remaining.abs() else detail.total.remaining,
                                    state.currencySymbol,
                                ),
                                labelColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                valueColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        val propertyId = detail.propertyId()
                        if (onOpenTenant != null || (onOpenProperty != null && propertyId != null)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (onOpenTenant != null) {
                                    AssistChip(
                                        onClick = { onOpenTenant(detail.tenantId) },
                                        label = { Text(stringResource(R.string.rent_view_tenant)) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                                if (onOpenProperty != null && propertyId != null) {
                                    AssistChip(
                                        onClick = { onOpenProperty(propertyId) },
                                        label = { Text(stringResource(R.string.rent_view_property)) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (!detail.detailLoaded) {
                    Text(
                        text = stringResource(R.string.rent_detail_stale_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                RentBreakdownCard(
                    detail = detail,
                    currencySymbol = state.currencySymbol,
                    onOpenPreviousPeriod = onOpenPreviousPeriod,
                )

                Text(
                    text = stringResource(R.string.rent_payments_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (detail.payments.isEmpty()) {
                    Text(
                        text = stringResource(R.string.rent_payments_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    detail.payments.forEach { payment ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = MoneyFormat.format(payment.amount, state.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = extended.success,
                                )
                                val methodLabel = payment.paymentMethodLabel
                                    ?.takeIf { it.isNotBlank() }
                                    ?: payment.paymentType.label()
                                Text(
                                    text = "${formatDisplayDate(payment.date)} · $methodLabel",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                payment.receiptLabel?.takeIf { it.isNotBlank() }?.let { label ->
                                    Text(
                                        text = stringResource(R.string.rent_payment_receipt, label),
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                    )
                                }
                                payment.reference?.takeIf { it.isNotBlank() }?.let { ref ->
                                    Text(text = ref, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                if (state.canWrite) {
                    if (detail.total.remaining > BigDecimal.ZERO) {
                        Button(
                            onClick = onOpenPaymentDialog,
                            enabled = state.isOnline &&
                                !state.paymentSaving &&
                                !state.adjustmentsSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_payments),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.rent_record_payment))
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenAdjustmentsDialog,
                        enabled = state.isOnline && !state.paymentSaving && !state.adjustmentsSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.rent_edit_adjustments))
                    }
                    if (!state.isOnline) {
                        Text(
                            text = stringResource(R.string.rent_online_controls_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onGenerateRentNotice,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.rent_pdf_notice))
                    }
                    OutlinedButton(
                        onClick = onGeneratePaymentReceipt,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.rent_pdf_receipt))
                    }
                    OutlinedButton(
                        onClick = onOpenWhatsApp,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_whatsapp),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.rent_whatsapp_reminder))
                    }
                }
            }
        }
    }

    if (state.paymentDialogVisible && detail != null) {
        RecordPaymentSheet(
            state = state,
            remaining = detail.total.remaining,
            onDismiss = onClosePaymentDialog,
            onAmountChange = onAmountChange,
            onDateChange = onDateChange,
            onTypeChange = onTypeChange,
            onPaymentMethodSelect = onPaymentMethodSelect,
            onOpenNewPaymentMethod = onOpenNewPaymentMethod,
            onCloseNewPaymentMethod = onCloseNewPaymentMethod,
            onNewPaymentMethodNameChange = onNewPaymentMethodNameChange,
            onConfirmNewPaymentMethod = onConfirmNewPaymentMethod,
            onReferenceChange = onReferenceChange,
            onFillRemaining = onFillRemaining,
            onConfirm = onSubmitPayment,
        )
    }

    if (state.adjustmentsDialogVisible && detail != null) {
        RentAdjustmentsDialog(
            state = state,
            onDismiss = onCloseAdjustmentsDialog,
            onAddDebt = onAddAdjustmentDebt,
            onRemoveDebt = onRemoveAdjustmentDebt,
            onDebtDescriptionChange = onDebtDescriptionChange,
            onDebtAmountChange = onDebtAmountChange,
            onAddDiscount = onAddAdjustmentDiscount,
            onRemoveDiscount = onRemoveAdjustmentDiscount,
            onDiscountDescriptionChange = onDiscountDescriptionChange,
            onDiscountAmountChange = onDiscountAmountChange,
            onConfirm = onSubmitAdjustments,
        )
    }
}

internal fun RentDetail.propertyId(): Int? =
    (preTaxAmounts + charges + debts + discounts + vats).firstNotNullOfOrNull { it.propertyId }

@Composable
internal fun RentBreakdownCard(
    detail: RentDetail,
    currencySymbol: String,
    onOpenPreviousPeriod: () -> Unit,
) {
    val extended = DeptosExtendedTheme.colors
    var showFullBreakdown by rememberSaveable { mutableStateOf(false) }
    val previousMonth = YearMonth.of(detail.year, detail.month).minusMonths(1)
    val previousLabel = String.format(Locale.US, "%04d/%02d", previousMonth.year, previousMonth.monthValue)
    val hasBalance = detail.total.balance > BigDecimal.ZERO
    val hasCredit = detail.total.remaining < BigDecimal.ZERO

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
                text = stringResource(R.string.rent_breakdown_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (showFullBreakdown || detail.total.preTaxAmount > BigDecimal.ZERO) {
                BreakdownStepSection(
                    title = stringResource(R.string.rent_step_1_base),
                    subtotal = detail.total.preTaxAmount,
                    items = detail.preTaxAmounts,
                    currencySymbol = currencySymbol,
                    hideZeroItems = !showFullBreakdown,
                )
            }
            if (showFullBreakdown || detail.total.charges > BigDecimal.ZERO) {
                BreakdownStepSection(
                    title = stringResource(R.string.rent_step_2_charges),
                    subtotal = detail.total.charges,
                    items = detail.charges,
                    currencySymbol = currencySymbol,
                    hideZeroItems = !showFullBreakdown,
                )
            }
            if (showFullBreakdown || detail.total.debts > BigDecimal.ZERO) {
                BreakdownStepSection(
                    title = stringResource(R.string.rent_step_3_debts),
                    subtotal = detail.total.debts,
                    items = detail.debts,
                    currencySymbol = currencySymbol,
                    hideZeroItems = !showFullBreakdown,
                )
            }
            if (showFullBreakdown || detail.total.discount > BigDecimal.ZERO) {
                BreakdownStepSection(
                    title = stringResource(R.string.rent_step_4_discounts),
                    subtotal = detail.total.discount,
                    items = detail.discounts,
                    currencySymbol = currencySymbol,
                    isDiscount = true,
                    hideZeroItems = !showFullBreakdown,
                )
            }
            if (showFullBreakdown || detail.total.vat > BigDecimal.ZERO) {
                BreakdownStepSection(
                    title = stringResource(R.string.rent_step_5_vat),
                    subtotal = detail.total.vat,
                    items = detail.vats,
                    currencySymbol = currencySymbol,
                    hideZeroItems = !showFullBreakdown,
                )
            }
            if (showFullBreakdown || hasBalance) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BreakdownRow(
                    label = if (hasBalance) {
                        stringResource(R.string.rent_balance_origin, previousLabel)
                    } else {
                        stringResource(R.string.rent_step_6_balance)
                    },
                    amount = MoneyFormat.format(detail.total.balance, currencySymbol),
                    bold = true,
                )
                if (hasBalance) {
                    TextButton(
                        onClick = onOpenPreviousPeriod,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.rent_view_previous_period))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = stringResource(R.string.rent_step_7_total),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            BreakdownRow(
                label = stringResource(R.string.rent_total_grand),
                amount = MoneyFormat.format(detail.total.grandTotal, currencySymbol),
                bold = true,
            )
            BreakdownRow(
                label = stringResource(R.string.rent_total_payments),
                amount = MoneyFormat.format(detail.total.payment, currencySymbol),
                amountColor = if (detail.total.payment > BigDecimal.ZERO) {
                    extended.success
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            BreakdownRow(
                label = stringResource(
                    if (hasCredit) R.string.rents_summary_credit else R.string.rent_total_remaining,
                ),
                amount = MoneyFormat.format(
                    if (hasCredit) detail.total.remaining.abs() else detail.total.remaining,
                    currencySymbol,
                ),
                bold = true,
                labelColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
                amountColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
            )
            TextButton(
                onClick = { showFullBreakdown = !showFullBreakdown },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (showFullBreakdown) {
                            R.string.rent_breakdown_show_compact
                        } else {
                            R.string.rent_breakdown_show_full
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun BreakdownStepSection(
    title: String,
    subtotal: BigDecimal,
    items: List<RentLineItem>,
    currencySymbol: String,
    isDiscount: Boolean = false,
    hideZeroItems: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val displayTotal = if (isDiscount && subtotal > BigDecimal.ZERO) {
            "-${MoneyFormat.format(subtotal, currencySymbol)}"
        } else {
            MoneyFormat.format(subtotal, currencySymbol)
        }
        BreakdownRow(label = title, amount = displayTotal, bold = true)
        items
            .filter { !hideZeroItems || it.amount > BigDecimal.ZERO }
            .forEach { item ->
                val desc = if (item.source == RentLineSource.MANUAL) {
                    "${item.description} (${stringResource(R.string.rent_source_manual)})"
                } else {
                    item.description
                }
                val itemAmount = if (isDiscount && item.amount > BigDecimal.ZERO) {
                    "-${MoneyFormat.format(item.amount, currencySymbol)}"
                } else {
                    MoneyFormat.format(item.amount, currencySymbol)
                }
                BreakdownRow(
                    label = "  · $desc",
                    amount = itemAmount,
                    bold = false,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
    }
}

@Composable
internal fun BreakdownRow(
    label: String,
    amount: String,
    bold: Boolean = false,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    amountColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = labelColor,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = amount,
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = amountColor,
            maxLines = 1,
        )
    }
}
