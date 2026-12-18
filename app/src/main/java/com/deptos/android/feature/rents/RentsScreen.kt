package com.deptos.android.feature.rents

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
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
import com.deptos.android.core.share.WhatsAppShare
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.ui.DatePickerField
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import java.math.BigDecimal
import java.time.YearMonth
import java.util.Locale

@Composable
fun RentsScreen(
    onOpenTenant: ((Int) -> Unit)? = null,
    onOpenProperty: ((Int) -> Unit)? = null,
    viewModel: RentsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedTenant = state.selectedTenantId
    val selectedTerm = state.selectedTerm
    if (selectedTenant != null && selectedTerm != null) {
        BackHandler(enabled = !state.paymentSaving && !state.adjustmentsSaving) { viewModel.closeDetail() }
        RentDetailScreen(
            state = state,
            onBack = viewModel::closeDetail,
            onRefresh = viewModel::refreshCurrentDetail,
            onOpenPreviousPeriod = viewModel::openPreviousPeriod,
            onOpenPaymentDialog = viewModel::openPaymentDialog,
            onClosePaymentDialog = viewModel::closePaymentDialog,
            onAmountChange = viewModel::onPaymentAmountChange,
            onDateChange = viewModel::onPaymentDateChange,
            onTypeChange = viewModel::onPaymentTypeChange,
            onPaymentMethodSelect = viewModel::onPaymentMethodSelect,
            onOpenNewPaymentMethod = viewModel::openNewPaymentMethod,
            onCloseNewPaymentMethod = viewModel::closeNewPaymentMethod,
            onNewPaymentMethodNameChange = viewModel::onNewPaymentMethodNameChange,
            onConfirmNewPaymentMethod = viewModel::createPaymentMethod,
            onReferenceChange = viewModel::onPaymentReferenceChange,
            onFillRemaining = viewModel::fillRemainingAmount,
            onSubmitPayment = viewModel::submitPayment,
            onConsumeSaved = viewModel::consumePaymentSaved,
            onOpenAdjustmentsDialog = viewModel::openAdjustmentsDialog,
            onCloseAdjustmentsDialog = viewModel::closeAdjustmentsDialog,
            onAddAdjustmentDebt = viewModel::addAdjustmentDebt,
            onRemoveAdjustmentDebt = viewModel::removeAdjustmentDebt,
            onDebtDescriptionChange = viewModel::onAdjustmentDebtDescriptionChange,
            onDebtAmountChange = viewModel::onAdjustmentDebtAmountChange,
            onAddAdjustmentDiscount = viewModel::addAdjustmentDiscount,
            onRemoveAdjustmentDiscount = viewModel::removeAdjustmentDiscount,
            onDiscountDescriptionChange = viewModel::onAdjustmentDiscountDescriptionChange,
            onDiscountAmountChange = viewModel::onAdjustmentDiscountAmountChange,
            onSubmitAdjustments = viewModel::submitAdjustments,
            onConsumeAdjustmentsSaved = viewModel::consumeAdjustmentsSaved,
            onOpenTenant = onOpenTenant,
            onOpenProperty = onOpenProperty,
            onGenerateRentNotice = viewModel::generateRentNotice,
            onGeneratePaymentReceipt = viewModel::generatePaymentReceipt,
            onConsumeGeneratedPdf = viewModel::consumeGeneratedPdf,
            onOpenWhatsApp = viewModel::openWhatsAppReminder,
            onConsumeWhatsAppUrl = viewModel::consumeWhatsAppUrl,
            onClearError = viewModel::clearError,
        )
    } else {
        RentsListScreen(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onPreviousMonth = viewModel::previousMonth,
            onNextMonth = viewModel::nextMonth,
            onSelectPeriod = viewModel::selectPeriod,
            onStatusChange = viewModel::onStatusFilterChange,
            onBuildingChange = viewModel::onBuildingFilterChange,
            onClearFilters = viewModel::clearFilters,
            onClearTenantFilter = viewModel::clearTenantFilter,
            onRefresh = viewModel::refresh,
            onOpenDetail = viewModel::openDetail,
            onQuickCharge = viewModel::quickCharge,
            onClearError = viewModel::clearError,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RentsListScreen(
    state: RentsUiState,
    onQueryChange: (String) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectPeriod: (Int, Int) -> Unit,
    onStatusChange: (RentStatus?) -> Unit,
    onBuildingChange: (Int?) -> Unit,
    onClearFilters: () -> Unit,
    onClearTenantFilter: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDetail: (Int, Long) -> Unit,
    onQuickCharge: (Int, Long, BigDecimal) -> Unit,
    onClearError: () -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.tenantIdFilter != null) {
                val bannerTenantName = state.rents
                    .firstOrNull { it.tenantId == state.tenantIdFilter }
                    ?.tenantName
                val bannerText = bannerTenantName?.let {
                    stringResource(R.string.rents_tenant_history_banner, it)
                } ?: stringResource(R.string.rents_tenant_history_banner_fallback)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearTenantFilter) {
                            Text(stringResource(R.string.rents_view_monthly))
                        }
                    }
                }
            } else {
                PeriodSelectorRow(
                    year = state.year,
                    month = state.month,
                    onPrevious = onPreviousMonth,
                    onNext = onNextMonth,
                    onPickPeriod = { pickerOpen = true },
                )
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.rents_search)) },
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
                        label = { Text(stringResource(R.string.rents_filter_all)) },
                    )
                    RentStatus.entries.forEach { status ->
                        FilterChip(
                            selected = state.statusFilter == status,
                            onClick = { onStatusChange(status) },
                            label = { Text(status.label()) },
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
            }

            if (!state.isOnline) {
                OfflineNoticeBanner(stringResource(R.string.rents_offline_banner))
            }

            RentMonthTotalsCard(
                totals = state.totals,
                currencySymbol = state.currencySymbol,
            )

            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(onClick = onClearError) {
                        Text(stringResource(R.string.rent_cancel))
                    }
                }
            }

            if (state.loading) {
                val loadingDescription = stringResource(R.string.loading_content_description)
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics { contentDescription = loadingDescription },
                )
            } else if (state.rents.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 24.dp),
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.rents_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (state.hasActiveFilters) {
                                TextButton(onClick = onClearFilters) {
                                    Text(stringResource(R.string.properties_clear_filters))
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.rents, key = { it.id }) { rent ->
                        RentSummaryCard(
                            rent = rent,
                            currencySymbol = state.currencySymbol,
                            canWrite = state.canWrite,
                            isOnline = state.isOnline,
                            onClick = { onOpenDetail(rent.tenantId, rent.term) },
                            onQuickCharge = { onQuickCharge(rent.tenantId, rent.term, rent.remaining) },
                        )
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        PeriodPickerDialog(
            initialYear = state.year,
            initialMonth = state.month,
            onDismiss = { pickerOpen = false },
            onConfirm = { y, m ->
                pickerOpen = false
                onSelectPeriod(y, m)
            },
        )
    }
}

@Composable
private fun PeriodSelectorRow(
    year: Int,
    month: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickPeriod: () -> Unit,
) {
    val label = String.format(Locale.US, "%04d/%02d", year, month)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.rents_prev_month),
            )
        }
        AssistChip(
            onClick = onPickPeriod,
            label = {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
        )
        IconButton(onClick = onNext) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.rents_next_month),
            )
        }
    }
}

@Composable
private fun PeriodPickerDialog(
    initialYear: Int,
    initialMonth: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    var selectedYear by rememberSaveable { mutableIntStateOf(initialYear) }
    var selectedMonth by rememberSaveable { mutableIntStateOf(initialMonth) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rents_period_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { if (selectedYear > 1970) selectedYear -= 1 }) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.rents_period_prev_year),
                        )
                    }
                    Text(
                        text = selectedYear.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = { if (selectedYear < 2100) selectedYear += 1 }) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.rents_period_next_year),
                        )
                    }
                }
                for (rowIndex in 0..2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (colIndex in 1..4) {
                            val monthValue = rowIndex * 4 + colIndex
                            FilterChip(
                                selected = selectedMonth == monthValue,
                                onClick = { selectedMonth = monthValue },
                                label = { Text(shortMonthLabel(monthValue)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedYear, selectedMonth) }) {
                Text(stringResource(R.string.rents_period_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.rent_cancel))
            }
        },
    )
}

@Composable
private fun RentMonthTotalsCard(
    totals: RentMonthTotals,
    currencySymbol: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.rents_summary_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TotalMetric(
                    label = stringResource(R.string.rents_summary_total),
                    value = MoneyFormat.format(totals.grandTotal, currencySymbol),
                )
                TotalMetric(
                    label = stringResource(R.string.rents_summary_paid),
                    value = MoneyFormat.format(totals.payment, currencySymbol),
                )
                TotalMetric(
                    label = stringResource(R.string.rents_summary_remaining),
                    value = MoneyFormat.format(totals.remaining, currencySymbol),
                )
            }
            Text(
                text = stringResource(
                    R.string.rents_summary_counts,
                    totals.count,
                    totals.paidCount,
                    totals.partiallyPaidCount,
                    totals.unpaidCount,
                    totals.notDueCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TotalMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun RentSummaryCard(
    rent: RentSummary,
    currencySymbol: String,
    canWrite: Boolean,
    isOnline: Boolean,
    onClick: () -> Unit,
    onQuickCharge: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                Text(
                    text = rent.tenantName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                RentStatusBadge(rent.status)
            }
            if (rent.propertyNames.isNotEmpty()) {
                Text(
                    text = rent.propertyNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = stringResource(
                    R.string.rents_period_range,
                    formatDisplayDate(rent.periodStart),
                    formatDisplayDate(rent.periodEnd),
                ) +
                    " · " + stringResource(R.string.rents_due_date, formatDisplayDate(rent.dueDate)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${stringResource(R.string.rents_summary_total)}: ${MoneyFormat.format(rent.grandTotal, currencySymbol)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "${stringResource(R.string.rents_summary_remaining)}: ${MoneyFormat.format(rent.remaining, currencySymbol)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${stringResource(R.string.rents_summary_paid)}: ${MoneyFormat.format(rent.payment, currencySymbol)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (canWrite) {
                    OutlinedButton(
                        onClick = onQuickCharge,
                        enabled = isOnline && rent.remaining > BigDecimal.ZERO,
                    ) {
                        Text(stringResource(R.string.rents_quick_charge))
                    }
                }
            }
            if (canWrite && !isOnline && rent.remaining > BigDecimal.ZERO) {
                Text(
                    text = stringResource(R.string.offline_control_requires_connection),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RentStatusBadge(status: RentStatus) {
    val (container, content) = when (status) {
        RentStatus.PAID ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        RentStatus.PARTIALLY_PAID ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        RentStatus.UNPAID ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        RentStatus.NOT_DUE ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = status.label(),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RentDetailScreen(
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack, enabled = !state.paymentSaving && !state.adjustmentsSaving) {
                    Text(stringResource(R.string.rent_back))
                }
                Text(
                    text = stringResource(R.string.rent_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRefresh, enabled = !state.detailRefreshing) {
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
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(onClick = onClearError) {
                        Text(stringResource(R.string.rent_cancel))
                    }
                }
            }

            if (detail == null) {
                if (state.detailRefreshing) {
                    val loadingDescription = stringResource(R.string.loading_content_description)
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(16.dp)
                            .semantics { contentDescription = loadingDescription },
                    )
                } else {
                    Text(
                        text = stringResource(R.string.rent_not_found),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = detail.tenantName,
                                style = MaterialTheme.typography.headlineSmall,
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
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.rents_due_date, formatDisplayDate(detail.dueDate)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val propertyId = detail.propertyId()
                        if (onOpenTenant != null || (onOpenProperty != null && propertyId != null)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (onOpenTenant != null) {
                                    OutlinedButton(onClick = { onOpenTenant(detail.tenantId) }) {
                                        Text(stringResource(R.string.rent_view_tenant))
                                    }
                                }
                                if (onOpenProperty != null && propertyId != null) {
                                    OutlinedButton(onClick = { onOpenProperty(propertyId) }) {
                                        Text(stringResource(R.string.rent_view_property))
                                    }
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
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = MoneyFormat.format(payment.amount, state.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val methodLabel = payment.paymentMethodLabel
                                    ?.takeIf { it.isNotBlank() }
                                    ?: payment.paymentType.label()
                                Text(
                                    text = "${formatDisplayDate(payment.date)} · $methodLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                payment.receiptLabel?.takeIf { it.isNotBlank() }?.let { label ->
                                    Text(
                                        text = stringResource(R.string.rent_payment_receipt, label),
                                        style = MaterialTheme.typography.bodySmall,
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
                    Button(
                        onClick = onOpenPaymentDialog,
                        enabled = detail.total.remaining > BigDecimal.ZERO &&
                            state.isOnline &&
                            !state.paymentSaving &&
                            !state.adjustmentsSaving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.rent_record_payment))
                    }
                    OutlinedButton(
                        onClick = onOpenAdjustmentsDialog,
                        enabled = state.isOnline && !state.paymentSaving && !state.adjustmentsSaving,
                        modifier = Modifier.fillMaxWidth(),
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
                    OutlinedButton(onClick = onGenerateRentNotice) {
                        Text(stringResource(R.string.rent_pdf_notice))
                    }
                    OutlinedButton(onClick = onGeneratePaymentReceipt) {
                        Text(stringResource(R.string.rent_pdf_receipt))
                    }
                    OutlinedButton(onClick = onOpenWhatsApp) {
                        Text(stringResource(R.string.rent_whatsapp_reminder))
                    }
                }
            }
        }
    }

    if (state.paymentDialogVisible && detail != null) {
        RecordPaymentDialog(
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

private fun RentDetail.propertyId(): Int? =
    (preTaxAmounts + charges + debts + discounts + vats).firstNotNullOfOrNull { it.propertyId }

private fun isPaymentMethodSelected(state: RentsUiState, method: PaymentMethod): Boolean =
    if (method.isStandard) {
        state.paymentMethod == null && state.paymentType == PaymentType.fromWire(method.code)
    } else {
        state.paymentMethod == method.code
    }

@Composable
private fun RentBreakdownCard(
    detail: RentDetail,
    currencySymbol: String,
    onOpenPreviousPeriod: () -> Unit,
) {
    var showFullBreakdown by rememberSaveable { mutableStateOf(false) }
    val previousMonth = YearMonth.of(detail.year, detail.month).minusMonths(1)
    val previousLabel = String.format(Locale.US, "%04d/%02d", previousMonth.year, previousMonth.monthValue)
    val hasBalance = detail.total.balance > BigDecimal.ZERO
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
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
                HorizontalDivider()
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
                    TextButton(onClick = onOpenPreviousPeriod) {
                        Text(stringResource(R.string.rent_view_previous_period))
                    }
                }
                HorizontalDivider()
            }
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
            )
            BreakdownRow(
                label = stringResource(R.string.rent_total_remaining),
                amount = MoneyFormat.format(detail.total.remaining, currencySymbol),
                bold = true,
            )
            TextButton(onClick = { showFullBreakdown = !showFullBreakdown }) {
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
            BreakdownRow(label = "  · $desc", amount = itemAmount, bold = false)
        }
    }
}

@Composable
private fun BreakdownRow(
    label: String,
    amount: String,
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
            text = amount,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun RecordPaymentDialog(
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
    AlertDialog(
        onDismissRequest = { if (!state.paymentSaving) onDismiss() },
        title = { Text(stringResource(R.string.rent_record_payment)) },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.isOnline) {
                    OfflineNoticeBanner(stringResource(R.string.rent_payment_online_required))
                }
                OutlinedTextField(
                    value = state.paymentAmount,
                    onValueChange = onAmountChange,
                    label = { Text(stringResource(R.string.rent_payment_amount)) },
                    enabled = enabled,
                    singleLine = true,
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
                    OutlinedButton(
                        onClick = onFillRemaining,
                        enabled = enabled,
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
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = state.isOnline && !state.paymentSaving,
            ) {
                Text(
                    stringResource(
                        if (state.paymentSaving) R.string.rent_payment_saving else R.string.rent_payment_confirm,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.paymentSaving) {
                Text(stringResource(R.string.rent_cancel))
            }
        },
    )
}

@Composable
private fun RentAdjustmentsDialog(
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
                HorizontalDivider()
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
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(10.dp),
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
                                label = stringResource(R.string.rent_preview_remaining_new_label),
                                amount = MoneyFormat.format(preview.newRemaining, state.currencySymbol),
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
            TextButton(onClick = onDismiss, enabled = !state.adjustmentsSaving) {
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(8.dp),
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
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(addLabel)
        }
    }
}
