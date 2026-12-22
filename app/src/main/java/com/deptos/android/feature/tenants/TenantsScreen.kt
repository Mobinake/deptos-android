package com.deptos.android.feature.tenants

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.ui.LocalAppSnackbar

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
