package com.deptos.android.feature.rents

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.datastore.RentFilterStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.share.WhatsAppLink
import com.deptos.android.data.repository.DefaultRentRepository
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.RentAdjustmentDraft
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.repository.PdfRepository
import com.deptos.android.domain.repository.PaymentMethodRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.RentRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val SHORT_MONTH_LABELS = listOf(
    "Ene", "Feb", "Mar", "Abr", "May", "Jun",
    "Jul", "Ago", "Sep", "Oct", "Nov", "Dic",
)

fun shortMonthLabel(month: Int): String =
    SHORT_MONTH_LABELS.getOrNull(month - 1) ?: month.toString()

@Serializable
data class RentAdjustmentRow(
    val id: Long = 0L,
    val description: String = "",
    val amount: String = "",
    val propertyId: Int? = null,
    val descriptionError: Boolean = false,
    val amountError: Boolean = false,
)

data class RentAdjustmentPreview(
    val currentGrandTotal: BigDecimal,
    val newGrandTotal: BigDecimal,
    val currentRemaining: BigDecimal,
    val newRemaining: BigDecimal,
) {
    val delta: BigDecimal get() = newGrandTotal.subtract(currentGrandTotal)
}

private fun List<RentAdjustmentRow>.validAmountSum(): BigDecimal =
    fold(MoneyFormat.ZERO) { acc, row ->
        val amount = row.amount.trim().toBigDecimalOrNull()?.takeIf { it > BigDecimal.ZERO }
        if (amount != null) acc.add(amount) else acc
    }.setScale(2, RoundingMode.HALF_UP)

data class RentsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val year: Int = YearMonth.now().year,
    val month: Int = YearMonth.now().monthValue,
    val query: String = "",
    val statusFilter: RentStatus? = null,
    val buildingFilterId: Int? = null,
    val buildings: List<Property> = emptyList(),
    val tenantIdFilter: Int? = null,
    val rents: List<RentSummary> = emptyList(),
    val totals: RentMonthTotals = RentMonthTotals.fromItems(emptyList()),
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val currencyCode: String = Organization.DEFAULT_CURRENCY,
    val organization: Organization? = null,
    val tenant: Tenant? = null,
    val generatedPdf: File? = null,
    val whatsAppUrl: String? = null,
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
    val paymentMethod: String? = null,
    val paymentReference: String = "",
    val paymentMethods: List<PaymentMethod> = emptyList(),
    val newPaymentMethodVisible: Boolean = false,
    val newPaymentMethodName: String = "",
    val newPaymentMethodError: Boolean = false,
    val creatingPaymentMethod: Boolean = false,
    val paymentSaving: Boolean = false,
    val paymentSaved: Boolean = false,
    val paymentAmountError: Boolean = false,
    val paymentDateError: Boolean = false,
    val adjustmentsDialogVisible: Boolean = false,
    val adjustmentDebts: List<RentAdjustmentRow> = emptyList(),
    val adjustmentDiscounts: List<RentAdjustmentRow> = emptyList(),
    val adjustmentsSaving: Boolean = false,
    val adjustmentsSaved: Boolean = false,
    val error: ApiFailure? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || buildingFilterId != null || statusFilter != null

    val adjustmentPreview: RentAdjustmentPreview?
        get() {
            val currentDetail = detail ?: return null
            val total = currentDetail.total
            val contractDebts = currentDetail.debts
                .filter { it.source != RentLineSource.MANUAL }
                .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
            val contractDiscounts = currentDetail.discounts
                .filter { it.source != RentLineSource.MANUAL }
                .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
            val newDebts = contractDebts.add(adjustmentDebts.validAmountSum())
            val newDiscounts = contractDiscounts.add(adjustmentDiscounts.validAmountSum())
            val newGrandTotal = total.preTaxAmount
                .add(total.charges)
                .add(newDebts)
                .subtract(newDiscounts)
                .add(total.vat)
                .add(total.balance)
                .setScale(2, RoundingMode.HALF_UP)
            val newRemaining = newGrandTotal.subtract(total.payment).setScale(2, RoundingMode.HALF_UP)
            return RentAdjustmentPreview(
                currentGrandTotal = total.grandTotal,
                newGrandTotal = newGrandTotal,
                currentRemaining = total.remaining,
                newRemaining = newRemaining,
            )
        }
}

@HiltViewModel
class RentsViewModel @Inject constructor(
    private val repository: RentRepository,
    private val realmRepository: RealmRepository,
    private val pdfRepository: PdfRepository,
    private val tenantRepository: TenantRepository,
    private val propertyRepository: PropertyRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val rentFilterStorage: RentFilterStorage,
    private val networkMonitor: NetworkMonitor,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private var listJob: Job? = null
    private var detailJob: Job? = null
    private var periodInitializedByUser = false
    private var rawRents: List<RentSummary> = emptyList()
    private var tenantsByServerId: Map<Int, Tenant> = emptyMap()
    private var propertiesByServerId: Map<Int, Property> = emptyMap()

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
            query = savedStateHandle[QUERY_KEY] ?: "",
            statusFilter = savedStateHandle.get<String>(STATUS_KEY)?.let(RentStatus::fromWire),
            buildingFilterId = savedStateHandle[BUILDING_FILTER_KEY],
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
            paymentMethod = savedStateHandle.get<String>(PAYMENT_METHOD_KEY),
            paymentReference = savedStateHandle.get<String>(PAYMENT_REFERENCE_KEY) ?: "",
            adjustmentsDialogVisible = savedStateHandle.get<Boolean>(ADJUSTMENTS_DIALOG_KEY) == true,
            adjustmentDebts = restoreAdjustmentRows(savedStateHandle.get<String>(ADJUSTMENTS_DEBTS_KEY)),
            adjustmentDiscounts = restoreAdjustmentRows(savedStateHandle.get<String>(ADJUSTMENTS_DISCOUNTS_KEY)),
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
            loadTenantForActions(restoredSelectedTenant)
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
                _uiState.update { it.copy(currencySymbol = symbol, currencyCode = code, organization = org) }
            }
        }
        viewModelScope.launch {
            paymentMethodRepository.observe().collect { methods ->
                _uiState.update { it.copy(paymentMethods = methods.filter { method -> method.active }) }
            }
        }
        viewModelScope.launch {
            paymentMethodRepository.refresh(includeInactive = false)
        }
        viewModelScope.launch {
            tenantRepository.observeTenants("", null).collect { tenants ->
                tenantsByServerId = tenants.mapNotNull { t -> t.serverId?.let { it to t } }.toMap()
                recomputeFilteredRents(loading = null)
            }
        }
        viewModelScope.launch {
            propertyRepository.observeProperties("", null).collect { properties ->
                propertiesByServerId = properties.mapNotNull { p -> p.serverId?.let { it to p } }.toMap()
                val buildings = properties.filter { it.type == PropertyKind.BUILDING && it.serverId != null }
                _uiState.update { it.copy(buildings = buildings) }
                recomputeFilteredRents(loading = null)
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

    fun onQueryChange(value: String) {
        savedStateHandle[QUERY_KEY] = value
        _uiState.update { it.copy(query = value) }
        recomputeFilteredRents(loading = null)
    }

    fun onBuildingFilterChange(buildingServerId: Int?) {
        savedStateHandle[BUILDING_FILTER_KEY] = buildingServerId
        _uiState.update { it.copy(buildingFilterId = buildingServerId) }
        recomputeFilteredRents(loading = null)
    }

    fun clearFilters() {
        savedStateHandle[QUERY_KEY] = ""
        savedStateHandle[BUILDING_FILTER_KEY] = null
        val statusChanged = _uiState.value.statusFilter != null
        savedStateHandle[STATUS_KEY] = null
        _uiState.update { it.copy(query = "", buildingFilterId = null, statusFilter = null, error = null) }
        if (statusChanged) {
            observeRents()
            refresh()
        } else {
            recomputeFilteredRents(loading = null)
        }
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
        val prevAdjustSignature = savedStateHandle.get<String>(ADJUSTMENTS_SIGNATURE_KEY)
        if (prevAdjustSignature != null && !prevAdjustSignature.startsWith("$currentKey|")) {
            clearAdjustmentsAttempt()
        }
        savedStateHandle[SELECTED_TENANT_ID_KEY] = tenantId
        savedStateHandle[SELECTED_TERM_KEY] = term
        _uiState.update {
            it.copy(
                selectedTenantId = tenantId,
                selectedTerm = term,
                detail = null,
                tenant = null,
                generatedPdf = null,
                whatsAppUrl = null,
                paymentSaved = false,
                adjustmentsSaved = false,
                error = null,
            )
        }
        observeDetail(tenantId, term)
        refreshDetail(tenantId, term)
        loadTenantForActions(tenantId)
    }

    private fun loadTenantForActions(tenantId: Int) {
        viewModelScope.launch {
            val localId = tenantRepository.findLocalIdByServerId(tenantId) ?: return@launch
            val tenant = tenantRepository.observeTenant(localId).first() ?: return@launch
            if (_uiState.value.selectedTenantId == tenantId) {
                _uiState.update { it.copy(tenant = tenant) }
            }
        }
    }

    fun generateRentNotice() {
        val state = _uiState.value
        val organization = state.organization
        val tenant = state.tenant
        val detail = state.detail
        if (organization == null || tenant == null || detail == null) {
            _uiState.update { it.copy(error = ApiFailure.Validation("No se pudo generar el PDF: faltan datos.")) }
            return
        }
        viewModelScope.launch {
            pdfRepository.rentNotice(organization, tenant, detail)
                .onSuccess { file -> _uiState.update { it.copy(generatedPdf = file, error = null) } }
                .onFailure { failure -> _uiState.update { it.copy(error = failure as? ApiFailure) } }
        }
    }

    fun generatePaymentReceipt() {
        val state = _uiState.value
        val organization = state.organization
        val tenant = state.tenant
        val detail = state.detail
        if (organization == null || tenant == null || detail == null) {
            _uiState.update { it.copy(error = ApiFailure.Validation("No se pudo generar el PDF: faltan datos.")) }
            return
        }
        viewModelScope.launch {
            pdfRepository.paymentReceipt(organization, tenant, detail, detail.payments.lastOrNull())
                .onSuccess { file -> _uiState.update { it.copy(generatedPdf = file, error = null) } }
                .onFailure { failure -> _uiState.update { it.copy(error = failure as? ApiFailure) } }
        }
    }

    fun consumeGeneratedPdf() {
        _uiState.update { it.copy(generatedPdf = null) }
    }

    fun openWhatsAppReminder() {
        val state = _uiState.value
        val detail = state.detail ?: return
        val tenant = state.tenant ?: return
        val phone = tenant.contacts.asSequence()
            .flatMap { listOfNotNull(it.phone1, it.phone2) }
            .firstOrNull { it.isNotBlank() }
        val symbol = state.currencySymbol
        val message = "Hola ${tenant.name}, te recordamos el alquiler del período " +
            "${detail.periodStart} al ${detail.periodEnd}: total " +
            "${MoneyFormat.format(detail.total.grandTotal, symbol)}, saldo pendiente " +
            "${MoneyFormat.format(detail.total.remaining, symbol)}. Vence el ${detail.dueDate}."
        val url = WhatsAppLink.buildUrl(phone, message)
        if (url == null) {
            _uiState.update { it.copy(error = ApiFailure.Validation("El inquilino no tiene teléfono para WhatsApp.")) }
            return
        }
        _uiState.update { it.copy(whatsAppUrl = url, error = null) }
    }

    fun consumeWhatsAppUrl() {
        _uiState.update { it.copy(whatsAppUrl = null) }
    }

    fun closeDetail() {
        val current = _uiState.value
        if (current.paymentSaving || current.adjustmentsSaving) return
        detailJob?.cancel()
        clearPaymentAttempt()
        clearAdjustmentsAttempt()
        savedStateHandle[SELECTED_TENANT_ID_KEY] = null
        savedStateHandle[SELECTED_TERM_KEY] = null
        savedStateHandle[PAYMENT_DIALOG_KEY] = false
        savedStateHandle[ADJUSTMENTS_DIALOG_KEY] = false
        savedStateHandle[ADJUSTMENTS_DEBTS_KEY] = null
        savedStateHandle[ADJUSTMENTS_DISCOUNTS_KEY] = null
        _uiState.update {
            it.copy(
                selectedTenantId = null,
                selectedTerm = null,
                detail = null,
                tenant = null,
                generatedPdf = null,
                whatsAppUrl = null,
                paymentDialogVisible = false,
                paymentSaved = false,
                paymentAmountError = false,
                paymentDateError = false,
                adjustmentsDialogVisible = false,
                adjustmentDebts = emptyList(),
                adjustmentDiscounts = emptyList(),
                adjustmentsSaved = false,
                error = null,
            )
        }
    }

    fun refreshCurrentDetail() {
        val tenantId = _uiState.value.selectedTenantId ?: return
        val term = _uiState.value.selectedTerm ?: return
        refreshDetail(tenantId, term)
    }

    fun openPreviousPeriod() {
        val currentDetail = _uiState.value.detail ?: return
        val state = _uiState.value
        if (state.paymentSaving || state.adjustmentsSaving) return
        val previous = YearMonth.of(currentDetail.year, currentDetail.month).minusMonths(1)
        val previousTerm = previous.year * 1_000_000L +
            previous.monthValue * 10_000L +
            currentDetail.term % 10_000L
        openDetail(currentDetail.tenantId, previousTerm)
    }

    fun openPaymentDialog() {
        val state = _uiState.value
        if (!state.canWrite || state.paymentSaving) return
        val remaining = state.detail?.total?.remaining ?: return
        if (remaining <= BigDecimal.ZERO) return
        showPaymentDialog(remaining.setScale(2, RoundingMode.HALF_UP).toPlainString())
    }

    fun quickCharge(tenantId: Int, term: Long, remaining: BigDecimal) {
        val state = _uiState.value
        if (!state.canWrite || state.paymentSaving) return
        if (remaining <= BigDecimal.ZERO) return
        openDetail(tenantId, term)
        showPaymentDialog(remaining.setScale(2, RoundingMode.HALF_UP).toPlainString())
    }

    private fun showPaymentDialog(defaultAmount: String) {
        val defaultDate = LocalDate.now().toString()
        savedStateHandle[PAYMENT_DIALOG_KEY] = true
        savedStateHandle[PAYMENT_AMOUNT_KEY] = defaultAmount
        savedStateHandle[PAYMENT_DATE_KEY] = defaultDate
        savedStateHandle[PAYMENT_TYPE_KEY] = PaymentType.TRANSFER.wire
        savedStateHandle[PAYMENT_METHOD_KEY] = null
        savedStateHandle[PAYMENT_REFERENCE_KEY] = ""
        _uiState.update {
            it.copy(
                paymentDialogVisible = true,
                paymentAmount = defaultAmount,
                paymentDate = defaultDate,
                paymentType = PaymentType.TRANSFER,
                paymentMethod = null,
                paymentReference = "",
                newPaymentMethodVisible = false,
                newPaymentMethodName = "",
                newPaymentMethodError = false,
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
        savedStateHandle[PAYMENT_METHOD_KEY] = null
        _uiState.update { it.copy(paymentType = type, paymentMethod = null, error = null) }
    }

    fun onPaymentMethodSelect(code: String) {
        val method = _uiState.value.paymentMethods.firstOrNull { it.code == code } ?: return
        if (method.isStandard) {
            val type = PaymentType.fromWire(method.code)
            savedStateHandle[PAYMENT_TYPE_KEY] = type.wire
            savedStateHandle[PAYMENT_METHOD_KEY] = null
            _uiState.update { it.copy(paymentType = type, paymentMethod = null, error = null) }
        } else {
            savedStateHandle[PAYMENT_METHOD_KEY] = method.code
            _uiState.update { it.copy(paymentMethod = method.code, error = null) }
        }
    }

    fun openNewPaymentMethod() {
        if (_uiState.value.paymentSaving || _uiState.value.creatingPaymentMethod) return
        _uiState.update {
            it.copy(newPaymentMethodVisible = true, newPaymentMethodError = false, error = null)
        }
    }

    fun closeNewPaymentMethod() {
        if (_uiState.value.creatingPaymentMethod) return
        _uiState.update { it.copy(newPaymentMethodVisible = false, newPaymentMethodError = false) }
    }

    fun onNewPaymentMethodNameChange(value: String) {
        _uiState.update { it.copy(newPaymentMethodName = value, newPaymentMethodError = false, error = null) }
    }

    fun createPaymentMethod() {
        val state = _uiState.value
        if (state.creatingPaymentMethod || state.paymentSaving) return
        val name = state.newPaymentMethodName.trim()
        if (name.isEmpty()) {
            _uiState.update { it.copy(newPaymentMethodError = true) }
            return
        }
        _uiState.update { it.copy(creatingPaymentMethod = true, newPaymentMethodError = false, error = null) }
        viewModelScope.launch {
            paymentMethodRepository.create(name = name, code = null)
                .onSuccess { method ->
                    savedStateHandle[PAYMENT_METHOD_KEY] = method.code
                    _uiState.update {
                        it.copy(
                            creatingPaymentMethod = false,
                            paymentMethod = method.code,
                            newPaymentMethodVisible = false,
                            newPaymentMethodName = "",
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(creatingPaymentMethod = false, error = failure as? ApiFailure)
                    }
                }
        }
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
            state.paymentMethod.orEmpty(),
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
                    paymentMethod = state.paymentMethod,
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
                    viewModelScope.launch { repository.refreshTenantRents(tenantId) }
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

    fun openAdjustmentsDialog() {
        val state = _uiState.value
        val detail = state.detail ?: return
        if (!state.canWrite || state.paymentSaving || state.adjustmentsSaving) return
        val debts = detail.debts
            .filter { it.source == RentLineSource.MANUAL }
            .mapIndexed { index, item ->
                RentAdjustmentRow(
                    id = index + 1L,
                    description = item.description,
                    amount = item.amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                    propertyId = item.propertyId,
                )
            }
        val discounts = detail.discounts
            .filter { it.source == RentLineSource.MANUAL }
            .mapIndexed { index, item ->
                RentAdjustmentRow(
                    id = index + 1L,
                    description = item.description,
                    amount = item.amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                    propertyId = item.propertyId,
                )
            }
        savedStateHandle[ADJUSTMENTS_DIALOG_KEY] = true
        persistAdjustmentRows(debts, discounts)
        _uiState.update {
            it.copy(
                adjustmentsDialogVisible = true,
                adjustmentDebts = debts,
                adjustmentDiscounts = discounts,
                adjustmentsSaved = false,
                error = null,
            )
        }
    }

    fun closeAdjustmentsDialog() {
        if (_uiState.value.adjustmentsSaving) return
        savedStateHandle[ADJUSTMENTS_DIALOG_KEY] = false
        savedStateHandle[ADJUSTMENTS_DEBTS_KEY] = null
        savedStateHandle[ADJUSTMENTS_DISCOUNTS_KEY] = null
        _uiState.update {
            it.copy(
                adjustmentsDialogVisible = false,
                adjustmentDebts = emptyList(),
                adjustmentDiscounts = emptyList(),
            )
        }
    }

    fun addAdjustmentDebt() {
        updateAdjustmentRows { debts, discounts ->
            val nextId = (debts.maxOfOrNull { it.id } ?: 0L) + 1L
            (debts + RentAdjustmentRow(id = nextId)) to discounts
        }
    }

    fun removeAdjustmentDebt(index: Int) {
        updateAdjustmentRows { debts, discounts ->
            debts.filterIndexed { i, _ -> i != index } to discounts
        }
    }

    fun onAdjustmentDebtDescriptionChange(index: Int, value: String) {
        updateAdjustmentRows { debts, discounts ->
            val trimmed = value.take(MAX_ADJUSTMENT_DESC_LENGTH)
            debts.mapIndexed { i, row ->
                if (i == index) row.copy(description = trimmed, descriptionError = false) else row
            } to discounts
        }
    }

    fun onAdjustmentDebtAmountChange(index: Int, value: String) {
        updateAdjustmentRows { debts, discounts ->
            debts.mapIndexed { i, row ->
                if (i == index) row.copy(amount = value, amountError = false) else row
            } to discounts
        }
    }

    fun addAdjustmentDiscount() {
        updateAdjustmentRows { debts, discounts ->
            val nextId = (discounts.maxOfOrNull { it.id } ?: 0L) + 1L
            debts to (discounts + RentAdjustmentRow(id = nextId))
        }
    }

    fun removeAdjustmentDiscount(index: Int) {
        updateAdjustmentRows { debts, discounts ->
            debts to discounts.filterIndexed { i, _ -> i != index }
        }
    }

    fun onAdjustmentDiscountDescriptionChange(index: Int, value: String) {
        updateAdjustmentRows { debts, discounts ->
            val trimmed = value.take(MAX_ADJUSTMENT_DESC_LENGTH)
            debts to discounts.mapIndexed { i, row ->
                if (i == index) row.copy(description = trimmed, descriptionError = false) else row
            }
        }
    }

    fun onAdjustmentDiscountAmountChange(index: Int, value: String) {
        updateAdjustmentRows { debts, discounts ->
            debts to discounts.mapIndexed { i, row ->
                if (i == index) row.copy(amount = value, amountError = false) else row
            }
        }
    }

    fun submitAdjustments() {
        val state = _uiState.value
        val tenantId = state.selectedTenantId ?: return
        val term = state.selectedTerm ?: return
        if (!state.canWrite || state.paymentSaving || state.adjustmentsSaving) return

        var hasError = false
        val validatedDebts = state.adjustmentDebts.map { row ->
            val descOk = row.description.trim().isNotEmpty()
            val amount = row.amount.trim().toBigDecimalOrNull()
            val amountOk = amount != null && amount > BigDecimal.ZERO
            if (!descOk || !amountOk) hasError = true
            row.copy(descriptionError = !descOk, amountError = !amountOk)
        }
        val validatedDiscounts = state.adjustmentDiscounts.map { row ->
            val descOk = row.description.trim().isNotEmpty()
            val amount = row.amount.trim().toBigDecimalOrNull()
            val amountOk = amount != null && amount > BigDecimal.ZERO
            if (!descOk || !amountOk) hasError = true
            row.copy(descriptionError = !descOk, amountError = !amountOk)
        }
        if (hasError) {
            _uiState.update {
                it.copy(
                    adjustmentDebts = validatedDebts,
                    adjustmentDiscounts = validatedDiscounts,
                )
            }
            return
        }

        if (!networkMonitor.currentOnline()) {
            _uiState.update {
                it.copy(
                    isOnline = false,
                    error = ApiFailure.Validation(
                        DefaultRentRepository.OFFLINE_ADJUSTMENT_MESSAGE,
                        DefaultRentRepository.OFFLINE_ADJUSTMENT_CODE,
                    ),
                )
            }
            return
        }

        val debtDrafts = validatedDebts.map { it.toDraft() }
        val discountDrafts = validatedDiscounts.map { it.toDraft() }
        val signature = buildAdjustmentsSignature(tenantId, term, debtDrafts, discountDrafts)
        val storedSignature = savedStateHandle.get<String>(ADJUSTMENTS_SIGNATURE_KEY)
        val storedKey = savedStateHandle.get<String>(ADJUSTMENTS_IDEMPOTENCY_KEY)
        val key = if (storedSignature == signature && !storedKey.isNullOrBlank()) {
            storedKey
        } else {
            UUID.randomUUID().toString()
        }
        savedStateHandle[ADJUSTMENTS_SIGNATURE_KEY] = signature
        savedStateHandle[ADJUSTMENTS_IDEMPOTENCY_KEY] = key

        _uiState.update { it.copy(adjustmentsSaving = true, adjustmentsSaved = false, error = null) }
        viewModelScope.launch {
            repository.adjustRent(
                tenantId = tenantId,
                term = term,
                draft = RentAdjustmentsDraft(
                    debts = debtDrafts,
                    discounts = discountDrafts,
                ),
                idempotencyKey = key,
            )
                .onSuccess {
                    clearAdjustmentsAttempt()
                    savedStateHandle[ADJUSTMENTS_DIALOG_KEY] = false
                    savedStateHandle[ADJUSTMENTS_DEBTS_KEY] = null
                    savedStateHandle[ADJUSTMENTS_DISCOUNTS_KEY] = null
                    _uiState.update {
                        it.copy(
                            adjustmentsSaving = false,
                            adjustmentsDialogVisible = false,
                            adjustmentDebts = emptyList(),
                            adjustmentDiscounts = emptyList(),
                            adjustmentsSaved = true,
                            error = null,
                        )
                    }
                    viewModelScope.launch { repository.refreshTenantRents(tenantId) }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(
                            adjustmentsSaving = false,
                            adjustmentsSaved = false,
                            isOnline = networkMonitor.currentOnline(),
                            error = failure as? ApiFailure,
                        )
                    }
                }
        }
    }

    fun consumeAdjustmentsSaved() {
        _uiState.update { it.copy(adjustmentsSaved = false) }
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
                rawRents = rents
                recomputeFilteredRents(loading = false)
            }
        }
    }

    private fun recomputeFilteredRents(loading: Boolean?) {
        val buildingsById = propertiesByServerId.values
            .filter { it.type == PropertyKind.BUILDING && it.serverId != null }
            .associateBy { it.serverId!! }
        _uiState.update { state ->
            val enriched = rawRents.map { rent ->
                val assigned = tenantsByServerId[rent.tenantId]
                    ?.properties
                    ?.mapNotNull { propertiesByServerId[it.propertyId] }
                    .orEmpty()
                val names = assigned.map { prop ->
                    val buildingName = prop.parentId?.let { buildingsById[it]?.name }
                    if (buildingName != null) "$buildingName · ${prop.name}" else prop.name
                }
                val bIds = assigned.mapNotNull { prop ->
                    prop.parentId ?: prop.serverId.takeIf { prop.type == PropertyKind.BUILDING }
                }.toSet()
                rent.copy(propertyNames = names, buildingIds = bIds)
            }
            val needle = state.query.trim()
            val buildingId = state.buildingFilterId
            val filtered = enriched.filter { rent ->
                val matchesBuilding = buildingId == null || buildingId in rent.buildingIds
                val matchesQuery = needle.isEmpty() ||
                    rent.tenantName.contains(needle, ignoreCase = true) ||
                    rent.propertyNames.any { it.contains(needle, ignoreCase = true) }
                matchesBuilding && matchesQuery
            }
            state.copy(
                rents = filtered,
                totals = RentMonthTotals.fromItems(filtered),
                loading = loading ?: state.loading,
            )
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

    private fun clearAdjustmentsAttempt() {
        savedStateHandle[ADJUSTMENTS_IDEMPOTENCY_KEY] = null
        savedStateHandle[ADJUSTMENTS_SIGNATURE_KEY] = null
    }

    private fun updateAdjustmentRows(
        transform: (List<RentAdjustmentRow>, List<RentAdjustmentRow>) -> Pair<List<RentAdjustmentRow>, List<RentAdjustmentRow>>,
    ) {
        if (_uiState.value.adjustmentsSaving) return
        _uiState.update { state ->
            val (nextDebts, nextDiscounts) = transform(state.adjustmentDebts, state.adjustmentDiscounts)
            persistAdjustmentRows(nextDebts, nextDiscounts)
            state.copy(
                adjustmentDebts = nextDebts,
                adjustmentDiscounts = nextDiscounts,
                error = null,
            )
        }
    }

    private fun persistAdjustmentRows(
        debts: List<RentAdjustmentRow>,
        discounts: List<RentAdjustmentRow>,
    ) {
        savedStateHandle[ADJUSTMENTS_DEBTS_KEY] = adjustmentsJson.encodeToString(debts)
        savedStateHandle[ADJUSTMENTS_DISCOUNTS_KEY] = adjustmentsJson.encodeToString(discounts)
    }

    private fun restoreAdjustmentRows(raw: String?): List<RentAdjustmentRow> =
        raw?.let { encoded ->
            runCatching { adjustmentsJson.decodeFromString<List<RentAdjustmentRow>>(encoded) }
                .getOrNull()
        }.orEmpty()

    private fun RentAdjustmentRow.toDraft(): RentAdjustmentDraft {
        val scaled = amount.trim().toBigDecimal().setScale(2, RoundingMode.HALF_UP).toPlainString()
        return RentAdjustmentDraft(
            description = description.trim(),
            amount = scaled,
            propertyId = propertyId,
        )
    }

    private fun buildAdjustmentsSignature(
        tenantId: Int,
        term: Long,
        debts: List<RentAdjustmentDraft>,
        discounts: List<RentAdjustmentDraft>,
    ): String {
        val debtsStr = debts.joinToString(",") { "${it.description}:${it.amount}:${it.propertyId ?: ""}" }
        val discountsStr = discounts.joinToString(",") { "${it.description}:${it.amount}:${it.propertyId ?: ""}" }
        return "$tenantId:$term|$debtsStr|$discountsStr"
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.RENT_WRITE)
    }

    companion object {
        const val YEAR_KEY = "rents_year"
        const val MONTH_KEY = "rents_month"
        const val QUERY_KEY = "rents_query"
        const val STATUS_KEY = "rents_status"
        const val BUILDING_FILTER_KEY = "rents_building_filter"
        const val TENANT_FILTER_KEY = "rents_tenant_filter"
        const val SELECTED_TENANT_ID_KEY = "rents_selected_tenant_id"
        const val SELECTED_TERM_KEY = "rents_selected_term"
        const val PAYMENT_DIALOG_KEY = "rents_payment_dialog"
        const val PAYMENT_AMOUNT_KEY = "rents_payment_amount"
        const val PAYMENT_DATE_KEY = "rents_payment_date"
        const val PAYMENT_TYPE_KEY = "rents_payment_type"
        const val PAYMENT_METHOD_KEY = "rents_payment_method"
        const val PAYMENT_REFERENCE_KEY = "rents_payment_reference"
        const val PAYMENT_IDEMPOTENCY_KEY = "rents_payment_idempotency_key"
        const val PAYMENT_SIGNATURE_KEY = "rents_payment_signature"
        const val ADJUSTMENTS_DIALOG_KEY = "rents_adjustments_dialog"
        const val ADJUSTMENTS_DEBTS_KEY = "rents_adjustments_debts"
        const val ADJUSTMENTS_DISCOUNTS_KEY = "rents_adjustments_discounts"
        const val ADJUSTMENTS_IDEMPOTENCY_KEY = "rents_adjustments_idempotency_key"
        const val ADJUSTMENTS_SIGNATURE_KEY = "rents_adjustments_signature"
        const val ROUTE_TENANT_ID_KEY = "tenantId"
        const val ROUTE_TERM_KEY = "term"
        private const val MAX_REFERENCE_LENGTH = 120
        private const val MAX_ADJUSTMENT_DESC_LENGTH = 255
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        private val adjustmentsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
