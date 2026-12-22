package com.deptos.android.feature.rents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.ui.label
import com.deptos.android.ui.theme.DeptosExtendedTheme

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

@Composable
internal fun RentStatusBadge(
    status: RentStatus,
    modifier: Modifier = Modifier,
) {
    val extended = DeptosExtendedTheme.colors
    val (container, content) = when (status) {
        RentStatus.PAID -> extended.successContainer to extended.onSuccessContainer
        RentStatus.PARTIALLY_PAID -> extended.warningContainer to extended.onWarningContainer
        RentStatus.UNPAID -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        RentStatus.NOT_DUE -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier,
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = status.label(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
