package com.deptos.android.feature.rents

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.datastore.RentFilterStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.data.repository.DefaultRentRepository
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.RentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RentsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val year: Int = YearMonth.now().year,
    val month: Int = YearMonth.now().monthValue,
    val statusFilter: RentStatus? = null,
    val tenantIdFilter: Int? = null,
    val rents: List<RentSummary> = emptyList(),
    val totals: RentMonthTotals = RentMonthTotals.fromItems(emptyList()),
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val currencyCode: String = Organization.DEFAULT_CURRENCY,
    val canWrite: Boolean = false,
    val isOnline: Boolean = true,
    val selectedTenantId: Int? = null,
    val selectedTerm: Long? = null,
    val detail: RentDetail? = null,
    val detailRefreshing: Boolean = false,
    val paymentDialogVisible: Boolean = false,
    val paymentAmount: String = "",
    val paymentDate: String = LocalDate.now().toString(),
    val paymentType: PaymentType = PaymentType.TRANSFER,
    val paymentReference: String = "",
    val paymentSaving: Boolean = false,
    val paymentSaved: Boolean = false,
    val paymentAmountError: Boolean = false,
    val paymentDateError: Boolean = false,
    val error: ApiFailure? = null,
)

@HiltViewModel
class RentsViewModel @Inject constructor(
    private val repository: RentRepository,
    private val realmRepository: RealmRepository,
    private val rentFilterStorage: RentFilterStorage,
    private val networkMonitor: NetworkMonitor,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private var listJob: Job? = null
    private var detailJob: Job? = null
    private var periodInitializedByUser = false

    private val restoredYear = savedStateHandle.get<Int>(YEAR_KEY)
    private val restoredMonth = savedStateHandle.get<Int>(MONTH_KEY)
    private val initialYearMonth = if (
        restoredYear != null &&
        restoredMonth != null &&
        restoredYear in 1970..2100 &&
        restoredMonth in 1..12
    ) {
        YearMonth.of(restoredYear, restoredMonth)
    } else {
        YearMonth.now()
    }

    private val initialTenantArg = savedStateHandle.get<Int>(ROUTE_TENANT_ID_KEY)
    private val initialTermArg = savedStateHandle.get<Long>(ROUTE_TERM_KEY)
    private val restoredTenantFilter = savedStateHandle.get<Int>(TENANT_FILTER_KEY) ?: initialTenantArg
    private val restoredSelectedTenant =
        savedStateHandle.get<Int>(SELECTED_TENANT_ID_KEY) ?: initialTenantArg?.takeIf { initialTermArg != null }
    private val restoredSelectedTerm = savedStateHandle.get<Long>(SELECTED_TERM_KEY) ?: initialTermArg

    private val _uiState = MutableStateFlow(
        RentsUiState(
            year = initialYearMonth.year,
            month = initialYearMonth.monthValue,
            statusFilter = savedStateHandle.get<String>(STATUS_KEY)?.let(RentStatus::fromWire),
            tenantIdFilter = restoredTenantFilter,
            canWrite = canWrite(auth.state.value),
            isOnline = networkMonitor.currentOnline(),
            selectedTenantId = restoredSelectedTenant,
            selectedTerm = restoredSelectedTerm,
            paymentDialogVisible = savedStateHandle.get<Boolean>(PAYMENT_DIALOG_KEY) == true,
            paymentAmount = savedStateHandle.get<String>(PAYMENT_AMOUNT_KEY) ?: "",
            paymentDate = savedStateHandle.get<String>(PAYMENT_DATE_KEY) ?: LocalDate.now().toString(),
            paymentType = savedStateHandle.get<String>(PAYMENT_TYPE_KEY)
                ?.let(PaymentType::fromWire)
                ?: PaymentType.TRANSFER,
            paymentReference = savedStateHandle.get<String>(PAYMENT_REFERENCE_KEY) ?: "",
        ),
    )
    val uiState: StateFlow<RentsUiState> = _uiState.asStateFlow()

    init {
        if (restoredTenantFilter != null) {
            savedStateHandle[TENANT_FILTER_KEY] = restoredTenantFilter
        }
        observeRents()
        if (restoredSelectedTenant != null && restoredSelectedTerm != null) {
            savedStateHandle[SELECTED_TENANT_ID_KEY] = restoredSelectedTenant
            savedStateHandle[SELECTED_TERM_KEY] = restoredSelectedTerm
            observeDetail(restoredSelectedTenant, restoredSelectedTerm)
            refreshDetail(restoredSelectedTenant, restoredSelectedTerm)
        }
        viewModelScope.launch {
            auth.state.collect { state ->
                _uiState.update { it.copy(canWrite = canWrite(state)) }
            }
        }
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }
        viewModelScope.launch {
            realmRepository.observe().collect { org ->
                val symbol = org?.currencySymbol?.takeIf { it.isNotBlank() }
                    ?: Organization.DEFAULT_CURRENCY_SYMBOL
                val code = org?.currency?.takeIf { it.isNotBlank() }
                    ?: Organization.DEFAULT_CURRENCY
                _uiState.update { it.copy(currencySymbol = symbol, currencyCode = code) }
            }
        }
        viewModelScope.launch {
            if (restoredYear == null || restoredMonth == null) {
                val stored = rentFilterStorage.read()
                if (stored != null && !periodInitializedByUser) {
                    savedStateHandle[YEAR_KEY] = stored.year
                    savedStateHandle[MONTH_KEY] = stored.month
                    _uiState.update { it.copy(year = stored.year, month = stored.month) }
                    observeRents()
                    refresh()
                    return@launch
                }
            }
            refresh()
        }
    }

    fun selectPeriod(year: Int, month: Int) {
        if (year !in 1970..2100 || month !in 1..12) return
        periodInitializedByUser = true
        savedStateHandle[YEAR_KEY] = year
        savedStateHandle[MONTH_KEY] = month
        _uiState.update {
            it.copy(
                year = year,
                month = month,
                tenantIdFilter = null,
                error = null,
            )
        }
        savedStateHandle[TENANT_FILTER_KEY] = null
        viewModelScope.launch { rentFilterStorage.write(year, month) }
        observeRents()
        refresh()
    }

    fun previousMonth() {
        val current = YearMonth.of(_uiState.value.year, _uiState.value.month).minusMonths(1)
        selectPeriod(current.year, current.monthValue)
    }

    fun nextMonth() {
        val current = YearMonth.of(_uiState.value.year, _uiState.value.month).plusMonths(1)
        selectPeriod(current.year, current.monthValue)
    }

    fun onStatusFilterChange(status: RentStatus?) {
        savedStateHandle[STATUS_KEY] = status?.wire
        _uiState.update { it.copy(statusFilter = status, error = null) }
        observeRents()
        refresh()
    }

    fun clearTenantFilter() {
        savedStateHandle[TENANT_FILTER_KEY] = null
        _uiState.update { it.copy(tenantIdFilter = null, error = null) }
        observeRents()
        refresh()
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        val state = _uiState.value
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            val result = if (state.tenantIdFilter != null) {
                repository.refreshTenantRents(state.tenantIdFilter).map { Unit }
            } else {
                repository.refreshMonthlyRents(state.year, state.month, state.statusFilter).map { Unit }
            }
            result
                .onSuccess {
                    _uiState.update { it.copy(refreshing = false, loading = false, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(refreshing = false, loading = false, error = failure as? ApiFailure)
                    }
                }
        }
    }

    fun openDetail(tenantId: Int, term: Long) {
        val currentKey = "$tenantId:$term"
        val prevSignature = savedStateHandle.get<String>(PAYMENT_SIGNATURE_KEY)
        if (prevSignature != null && !prevSignature.startsWith("$currentKey|")) {
            clearPaymentAttempt()
        }
        savedStateHandle[SELECTED_TENANT_ID_KEY] = tenantId
        savedStateHandle[SELECTED_TERM_KEY] = term
        _uiState.update {
            it.copy(
                selectedTenantId = tenantId,
                selectedTerm = term,
                detail = null,
                paymentSaved = false,
                error = null,
            )
        }
        observeDetail(tenantId, term)
        refreshDetail(tenantId, term)
    }

    fun closeDetail() {
        if (_uiState.value.paymentSaving) return
        detailJob?.cancel()
        clearPaymentAttempt()
        savedStateHandle[SELECTED_TENANT_ID_KEY] = null
        savedStateHandle[SELECTED_TERM_KEY] = null
        savedStateHandle[PAYMENT_DIALOG_KEY] = false
        _uiState.update {
            it.copy(
                selectedTenantId = null,
                selectedTerm = null,
                detail = null,
                paymentDialogVisible = false,
                paymentSaved = false,
                paymentAmountError = false,
                paymentDateError = false,
                error = null,
            )
        }
    }

    fun refreshCurrentDetail() {
        val tenantId = _uiState.value.selectedTenantId ?: return
        val term = _uiState.value.selectedTerm ?: return
        refreshDetail(tenantId, term)
    }

    fun openPaymentDialog() {
        val state = _uiState.value
        if (!state.canWrite || state.paymentSaving) return
        val defaultAmount = state.detail?.total?.remaining
            ?.takeIf { it > BigDecimal.ZERO }
            ?.setScale(2, RoundingMode.HALF_UP)
            ?.toPlainString()
            ?: ""
        val defaultDate = LocalDate.now().toString()
        savedStateHandle[PAYMENT_DIALOG_KEY] = true
        savedStateHandle[PAYMENT_AMOUNT_KEY] = defaultAmount
        savedStateHandle[PAYMENT_DATE_KEY] = defaultDate
        savedStateHandle[PAYMENT_TYPE_KEY] = PaymentType.TRANSFER.wire
        savedStateHandle[PAYMENT_REFERENCE_KEY] = ""
        _uiState.update {
            it.copy(
                paymentDialogVisible = true,
                paymentAmount = defaultAmount,
                paymentDate = defaultDate,
                paymentType = PaymentType.TRANSFER,
                paymentReference = "",
                paymentAmountError = false,
                paymentDateError = false,
                paymentSaved = false,
                error = null,
            )
        }
    }

    fun closePaymentDialog() {
        if (_uiState.value.paymentSaving) return
        savedStateHandle[PAYMENT_DIALOG_KEY] = false
        _uiState.update {
            it.copy(
                paymentDialogVisible = false,
                paymentAmountError = false,
                paymentDateError = false,
            )
        }
    }

    fun onPaymentAmountChange(value: String) {
        savedStateHandle[PAYMENT_AMOUNT_KEY] = value
        _uiState.update { it.copy(paymentAmount = value, paymentAmountError = false, error = null) }
    }

    fun onPaymentDateChange(value: String) {
        savedStateHandle[PAYMENT_DATE_KEY] = value
        _uiState.update { it.copy(paymentDate = value, paymentDateError = false, error = null) }
    }

    fun onPaymentTypeChange(type: PaymentType) {
        savedStateHandle[PAYMENT_TYPE_KEY] = type.wire
        _uiState.update { it.copy(paymentType = type, error = null) }
    }

    fun onPaymentReferenceChange(value: String) {
        val trimmed = value.take(MAX_REFERENCE_LENGTH)
        savedStateHandle[PAYMENT_REFERENCE_KEY] = trimmed
        _uiState.update { it.copy(paymentReference = trimmed, error = null) }
    }

    fun fillRemainingAmount() {
        val remaining = _uiState.value.detail?.total?.remaining ?: return
        if (remaining <= BigDecimal.ZERO) return
        onPaymentAmountChange(remaining.setScale(2, RoundingMode.HALF_UP).toPlainString())
    }

    fun submitPayment() {
        val state = _uiState.value
        val tenantId = state.selectedTenantId ?: return
        val term = state.selectedTerm ?: return
        if (!state.canWrite || state.paymentSaving) return

        val amount = state.paymentAmount.trim().toBigDecimalOrNull()
        val amountValid = amount != null && amount > BigDecimal.ZERO
        val dateTrimmed = state.paymentDate.trim()
        val dateValid = DATE_REGEX.matches(dateTrimmed) &&
            runCatching { LocalDate.parse(dateTrimmed) }.isSuccess

        if (!amountValid || !dateValid) {
            _uiState.update {
                it.copy(
                    paymentAmountError = !amountValid,
                    paymentDateError = !dateValid,
                )
            }
            return
        }

        if (!networkMonitor.currentOnline()) {
            _uiState.update {
                it.copy(
                    isOnline = false,
                    error = ApiFailure.Validation(
                        DefaultRentRepository.OFFLINE_PAYMENT_MESSAGE,
                        DefaultRentRepository.OFFLINE_PAYMENT_CODE,
                    ),
                )
            }
            return
        }

        val scaledAmount = amount!!.setScale(2, RoundingMode.HALF_UP).toPlainString()
        val reference = state.paymentReference.trim().takeIf { it.isNotEmpty() }
        val signature = listOf(
            "$tenantId:$term",
            scaledAmount,
            dateTrimmed,
            state.paymentType.wire,
            reference.orEmpty(),
        ).joinToString("|")
        val storedSignature = savedStateHandle.get<String>(PAYMENT_SIGNATURE_KEY)
        val storedKey = savedStateHandle.get<String>(PAYMENT_IDEMPOTENCY_KEY)
        val key = if (storedSignature == signature && !storedKey.isNullOrBlank()) {
            storedKey
        } else {
            UUID.randomUUID().toString()
        }
        savedStateHandle[PAYMENT_SIGNATURE_KEY] = signature
        savedStateHandle[PAYMENT_IDEMPOTENCY_KEY] = key

        _uiState.update { it.copy(paymentSaving = true, paymentSaved = false, error = null) }
        viewModelScope.launch {
            repository.recordPayment(
                tenantId = tenantId,
                term = term,
                draft = RentPaymentDraft(
                    amount = scaledAmount,
                    date = dateTrimmed,
                    paymentType = state.paymentType,
                    reference = reference,
                ),
                idempotencyKey = key,
            )
                .onSuccess {
                    clearPaymentAttempt()
                    savedStateHandle[PAYMENT_DIALOG_KEY] = false
                    _uiState.update {
                        it.copy(
                            paymentSaving = false,
                            paymentDialogVisible = false,
                            paymentSaved = true,
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(
                            paymentSaving = false,
                            paymentSaved = false,
                            isOnline = networkMonitor.currentOnline(),
                            error = failure as? ApiFailure,
                        )
                    }
                }
        }
    }

    fun consumePaymentSaved() {
        _uiState.update { it.copy(paymentSaved = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observeRents() {
        listJob?.cancel()
        val state = _uiState.value
        listJob = viewModelScope.launch {
            val flow = if (state.tenantIdFilter != null) {
                repository.observeTenantRents(state.tenantIdFilter)
            } else {
                repository.observeMonthlyRents(state.year, state.month, state.statusFilter)
            }
            flow.collect { rents ->
                _uiState.update {
                    it.copy(
                        rents = rents,
                        totals = RentMonthTotals.fromItems(rents),
                        loading = false,
                    )
                }
            }
        }
    }

    private fun observeDetail(tenantId: Int, term: Long) {
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            repository.observeRentDetail(tenantId, term).collect { detail ->
                _uiState.update { it.copy(detail = detail) }
            }
        }
    }

    private fun refreshDetail(tenantId: Int, term: Long) {
        _uiState.update { it.copy(detailRefreshing = true) }
        viewModelScope.launch {
            repository.refreshRentDetail(tenantId, term)
                .onSuccess {
                    _uiState.update { it.copy(detailRefreshing = false) }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(detailRefreshing = false, error = failure as? ApiFailure)
                    }
                }
        }
    }

    private fun clearPaymentAttempt() {
        savedStateHandle[PAYMENT_IDEMPOTENCY_KEY] = null
        savedStateHandle[PAYMENT_SIGNATURE_KEY] = null
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.RENT_WRITE)
    }

    companion object {
        const val YEAR_KEY = "rents_year"
        const val MONTH_KEY = "rents_month"
        const val STATUS_KEY = "rents_status"
        const val TENANT_FILTER_KEY = "rents_tenant_filter"
        const val SELECTED_TENANT_ID_KEY = "rents_selected_tenant_id"
        const val SELECTED_TERM_KEY = "rents_selected_term"
        const val PAYMENT_DIALOG_KEY = "rents_payment_dialog"
        const val PAYMENT_AMOUNT_KEY = "rents_payment_amount"
        const val PAYMENT_DATE_KEY = "rents_payment_date"
        const val PAYMENT_TYPE_KEY = "rents_payment_type"
        const val PAYMENT_REFERENCE_KEY = "rents_payment_reference"
        const val PAYMENT_IDEMPOTENCY_KEY = "rents_payment_idempotency_key"
        const val PAYMENT_SIGNATURE_KEY = "rents_payment_signature"
        const val ROUTE_TENANT_ID_KEY = "tenantId"
        const val ROUTE_TERM_KEY = "term"
        private const val MAX_REFERENCE_LENGTH = 120
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}
