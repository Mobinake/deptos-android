package com.deptos.android.feature.tenants

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.data.repository.DefaultTenantRepository
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailSendRequest
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.domain.repository.DocumentRepository
import com.deptos.android.domain.repository.EmailRepository
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PdfRepository
import com.deptos.android.domain.repository.PaymentMethodRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.TemplateRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class TenantSortOrder {
    NAME_ASC,
    NAME_DESC,
    END_DATE_ASC,
    ;

    companion object {
        fun fromName(value: String?): TenantSortOrder =
            entries.firstOrNull { it.name == value } ?: NAME_ASC
    }
}

data class TenantRenewPreview(
    val currentEndDate: String,
    val newEndDate: String,
)

data class TenantTerminationPreview(
    val depositBalance: BigDecimal,
    val refundAmount: BigDecimal,
    val resultingDepositBalance: BigDecimal,
    val futurePeriods: Int?,
)

data class TenantsUiState(
    val loading: Boolean = true,
    val tenants: List<Tenant> = emptyList(),
    val query: String = "",
    val statusFilter: TenantStatus? = null,
    val buildingFilterId: Int? = null,
    val sortOrder: TenantSortOrder = TenantSortOrder.NAME_ASC,
    val hasAnyData: Boolean = false,
    val canWrite: Boolean = false,
    val leases: List<Lease> = emptyList(),
    val properties: List<Property> = emptyList(),
    val buildings: List<Property> = emptyList(),
    val formVisible: Boolean = false,
    val editingLocalId: String? = null,
    val form: TenantForm = TenantForm(),
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val leaseError: Boolean = false,
    val datesError: Boolean = false,
    val vatRatioError: Boolean = false,
    val discountError: Boolean = false,
    val capitalError: Boolean = false,
    val expectedDepositError: Boolean = false,
    val contactsError: Boolean = false,
    val propertiesError: Boolean = false,
    val propertyRentError: Boolean = false,
    val detailLocalId: String? = null,
    val detail: Tenant? = null,
    val deleting: Boolean = false,
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val renewed: Boolean = false,
    val terminated: Boolean = false,
    val renewing: Boolean = false,
    val pendingRenewLocalId: String? = null,
    val depositSaving: Boolean = false,
    val depositSaved: Boolean = false,
    val paymentMethods: List<PaymentMethod> = emptyList(),
    val isOnline: Boolean = true,
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val terminateDialogVisible: Boolean = false,
    val terminationDate: String = LocalDate.now().toString(),
    val terminationDateError: Boolean = false,
    val terminationRefundAmount: String = "",
    val terminationRefundAmountError: Boolean = false,
    val terminationRefundPaymentType: PaymentType = PaymentType.TRANSFER,
    val terminationRefundReference: String = "",
    val terminationNotes: String = "",
    val terminating: Boolean = false,
    val terminationResult: TenantTerminationResult? = null,
    val canWriteDocuments: Boolean = false,
    val organization: Organization? = null,
    val templates: List<Template> = emptyList(),
    val documents: List<Document> = emptyList(),
    val emailDialogVisible: Boolean = false,
    val emailTo: String = "",
    val emailSubject: String = "",
    val emailBody: String = "",
    val emailKind: EmailKind = EmailKind.RENT_NOTICE,
    val emailTemplateId: Int? = null,
    val emailDocumentId: Int? = null,
    val emailSending: Boolean = false,
    val emailSent: Boolean = false,
    val generatedPdf: File? = null,
    val error: ApiFailure? = null,
    val deleteCheck: DeleteCheck? = null,
    val deleteCheckLoading: Boolean = false,
    val deleteCheckError: ApiFailure? = null,
    val deleteCheckLocalId: String? = null,
    val deleteCheckVisible: Boolean = false,
    val duplicateWarning: DuplicateWarning? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || statusFilter != null || buildingFilterId != null

    val renewPreview: TenantRenewPreview?
        get() {
            val tenant = detail ?: return null
            val lease = leases.firstOrNull { it.serverId == tenant.leaseId } ?: return null
            val currentEnd = parseLocalDate(tenant.endDate) ?: return null
            return TenantRenewPreview(
                currentEndDate = currentEnd.toString(),
                newEndDate = extendEndDate(currentEnd, lease.numberOfTerms, lease.timeRange).toString(),
            )
        }

    val terminationPreview: TenantTerminationPreview?
        get() {
            val tenant = detail ?: return null
            val balance = MoneyFormat.parse(tenant.depositBalance).setScale(2, RoundingMode.HALF_UP)
            val refund = terminationRefundAmount.trim().toBigDecimalOrNull()
                ?.takeIf { it >= BigDecimal.ZERO }
                ?.setScale(2, RoundingMode.HALF_UP)
                ?: MoneyFormat.ZERO
            val termination = parseLocalDate(terminationDate)
            val end = parseLocalDate(tenant.endDate)
            val futurePeriods = if (termination != null && end != null) {
                countFuturePeriods(termination, end)
            } else {
                null
            }
            return TenantTerminationPreview(
                depositBalance = balance,
                refundAmount = refund,
                resultingDepositBalance = balance.subtract(refund).setScale(2, RoundingMode.HALF_UP),
                futurePeriods = futurePeriods,
            )
        }
}

private fun parseLocalDate(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

private fun extendEndDate(current: LocalDate, numberOfTerms: Int, timeRange: LeaseTimeRange): LocalDate =
    when (timeRange) {
        LeaseTimeRange.HOURS -> current.atStartOfDay().plusHours(numberOfTerms.toLong()).toLocalDate()
        LeaseTimeRange.DAYS -> current.plusDays(numberOfTerms.toLong())
        LeaseTimeRange.WEEKS -> current.plusWeeks(numberOfTerms.toLong())
        LeaseTimeRange.MONTHS -> current.plusMonths(numberOfTerms.toLong())
        LeaseTimeRange.YEARS -> current.plusYears(numberOfTerms.toLong())
    }

private fun countFuturePeriods(termination: LocalDate, end: LocalDate): Int {
    val terminationMonth = termination.year * 12 + (termination.monthValue - 1)
    val endMonth = end.year * 12 + (end.monthValue - 1)
    return (endMonth - terminationMonth).coerceAtLeast(0)
}

@HiltViewModel
class TenantsViewModel @Inject constructor(
    private val repository: TenantRepository,
    private val leaseRepository: LeaseRepository,
    private val propertyRepository: PropertyRepository,
    private val realmRepository: RealmRepository,
    private val pdfRepository: PdfRepository,
    private val emailRepository: EmailRepository,
    private val templateRepository: TemplateRepository,
    private val documentRepository: DocumentRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val networkMonitor: NetworkMonitor,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
    private val json: Json,
) : ViewModel() {
    private var listJob: Job? = null
    private var allJob: Job? = null
    private var detailJob: Job? = null
    private var latestTenants: List<Tenant> = emptyList()

    private val _uiState = MutableStateFlow(
        TenantsUiState(
            query = savedStateHandle[QUERY_KEY] ?: "",
            statusFilter = savedStateHandle.get<String>(STATUS_KEY)?.let(TenantStatus::fromWire),
            buildingFilterId = savedStateHandle[BUILDING_FILTER_KEY],
            sortOrder = TenantSortOrder.fromName(savedStateHandle[SORT_KEY]),
            canWrite = canWrite(auth.state.value),
            canWriteDocuments = canWriteDocuments(auth.state.value),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            editingLocalId = savedStateHandle[EDITING_KEY],
            form = restoreForm(),
            detailLocalId = savedStateHandle[DETAIL_KEY],
            isOnline = networkMonitor.currentOnline(),
            terminateDialogVisible = savedStateHandle.get<Boolean>(TERMINATE_DIALOG_KEY) == true,
            terminationDate = savedStateHandle.get<String>(TERMINATE_DATE_KEY) ?: LocalDate.now().toString(),
            terminationRefundAmount = savedStateHandle.get<String>(TERMINATE_REFUND_AMOUNT_KEY) ?: "",
            terminationRefundPaymentType = savedStateHandle.get<String>(TERMINATE_REFUND_TYPE_KEY)
                ?.let(PaymentType::fromWire)
                ?: PaymentType.TRANSFER,
            terminationRefundReference = savedStateHandle.get<String>(TERMINATE_REFUND_REF_KEY) ?: "",
            terminationNotes = savedStateHandle.get<String>(TERMINATE_NOTES_KEY) ?: "",
        ),
    )
    val uiState: StateFlow<TenantsUiState> = _uiState.asStateFlow()

    init {
        observeList()
        observeHasData()
        viewModelScope.launch {
            auth.state.collect { state ->
                val allowed = canWrite(state)
                val allowedDocuments = canWriteDocuments(state)
                _uiState.update { it.copy(canWrite = allowed, canWriteDocuments = allowedDocuments) }
            }
        }
        val openLocalId = savedStateHandle.get<String>(OPEN_LOCAL_ID_KEY)?.takeIf { it.isNotBlank() }
        val openServerId = savedStateHandle.get<Int>(OPEN_SERVER_ID_KEY)
        if (openLocalId != null || openServerId != null) {
            savedStateHandle[OPEN_LOCAL_ID_KEY] = null
            savedStateHandle[OPEN_SERVER_ID_KEY] = null
            openRouteDetail(openLocalId, openServerId)
        } else {
            restoreDetail()
        }
        viewModelScope.launch {
            leaseRepository.observeLeases().collect { leases ->
                _uiState.update { it.copy(leases = leases) }
            }
        }
        viewModelScope.launch {
            propertyRepository.observeProperties().collect { properties ->
                val buildings = properties.filter { it.type == PropertyKind.BUILDING && it.serverId != null }
                _uiState.update { state ->
                    state.copy(
                        properties = properties,
                        buildings = buildings,
                        tenants = applyFiltersAndSort(
                            tenants = latestTenants,
                            properties = properties,
                            buildingFilterId = state.buildingFilterId,
                            order = state.sortOrder,
                        ),
                    )
                }
            }
        }
        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOnline = online) }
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
            realmRepository.observe().collect { org ->
                val symbol = org?.currencySymbol?.takeIf { it.isNotBlank() }
                    ?: Organization.DEFAULT_CURRENCY_SYMBOL
                _uiState.update { it.copy(currencySymbol = symbol, organization = org) }
            }
        }
        viewModelScope.launch {
            templateRepository.observeAll().collect { templates ->
                _uiState.update { it.copy(templates = templates) }
            }
        }
        viewModelScope.launch {
            documentRepository.observeAll().collect { documents ->
                _uiState.update { it.copy(documents = documents) }
            }
        }
    }

    fun onQueryChange(value: String) {
        savedStateHandle[QUERY_KEY] = value
        _uiState.update { it.copy(query = value) }
        observeList()
    }

    fun onStatusFilterChange(status: TenantStatus?) {
        savedStateHandle[STATUS_KEY] = status?.wire
        _uiState.update { it.copy(statusFilter = status) }
        observeList()
    }

    fun onBuildingFilterChange(buildingServerId: Int?) {
        savedStateHandle[BUILDING_FILTER_KEY] = buildingServerId
        _uiState.update { state ->
            state.copy(
                buildingFilterId = buildingServerId,
                tenants = applyFiltersAndSort(
                    tenants = latestTenants,
                    properties = state.properties,
                    buildingFilterId = buildingServerId,
                    order = state.sortOrder,
                ),
            )
        }
    }

    fun onSortOrderChange(order: TenantSortOrder) {
        savedStateHandle[SORT_KEY] = order.name
        _uiState.update { state ->
            state.copy(
                sortOrder = order,
                tenants = applyFiltersAndSort(
                    tenants = latestTenants,
                    properties = state.properties,
                    buildingFilterId = state.buildingFilterId,
                    order = order,
                ),
            )
        }
    }

    fun clearFilters() {
        savedStateHandle[QUERY_KEY] = ""
        savedStateHandle[STATUS_KEY] = null
        savedStateHandle[BUILDING_FILTER_KEY] = null
        _uiState.update { it.copy(query = "", statusFilter = null, buildingFilterId = null) }
        observeList()
    }

    fun openCreateForm() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        clearDepositAttempt()
        val form = TenantForm(contacts = listOf(TenantContactForm()))
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[DETAIL_KEY] = null
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = null,
                detailLocalId = null,
                detail = null,
                error = null,
            ).clearedErrors()
        }
    }

    fun openEditForm(tenant: Tenant) {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        clearDepositAttempt()
        val form = tenant.toForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = tenant.localId
        savedStateHandle[DETAIL_KEY] = null
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = tenant.localId,
                detailLocalId = null,
                detail = null,
                error = null,
            ).clearedErrors()
        }
    }

    fun closeForm() {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_VISIBLE_KEY] = false
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[FORM_KEY] = null
        _uiState.update {
            it.copy(
                formVisible = false,
                editingLocalId = null,
                form = TenantForm(),
                error = null,
            ).clearedErrors()
        }
    }

    fun onFormChange(form: TenantForm) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        _uiState.update { it.copy(form = form, error = null).clearedErrors() }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val validation = validate(current.form)
        if (!validation.valid) {
            _uiState.update {
                it.copy(
                    nameError = validation.nameError,
                    leaseError = validation.leaseError,
                    datesError = validation.datesError,
                    vatRatioError = validation.vatRatioError,
                    discountError = validation.discountError,
                    capitalError = validation.capitalError,
                    expectedDepositError = validation.expectedDepositError,
                    contactsError = validation.contactsError,
                    propertiesError = validation.propertiesError,
                    propertyRentError = validation.propertyRentError,
                )
            }
            return
        }

        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val draft = current.form.toDraft()
            if (current.duplicateWarning == null) {
                val warning = repository.duplicateWarning(current.editingLocalId, draft)
                if (warning != null) {
                    _uiState.update { it.copy(saving = false, duplicateWarning = warning) }
                    return@launch
                }
            }
            val result = if (current.editingLocalId == null) {
                repository.create(draft)
            } else {
                repository.update(current.editingLocalId, draft)
            }
            result
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    savedStateHandle[EDITING_KEY] = null
                    savedStateHandle[FORM_KEY] = null
                    savedStateHandle[DETAIL_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            saved = true,
                            formVisible = false,
                            editingLocalId = null,
                            form = TenantForm(),
                            detailLocalId = null,
                            detail = null,
                            error = null,
                        ).clearedErrors()
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun openDetail(localId: String) {
        val current = _uiState.value
        if (current.saving || current.deleting || current.terminating) return
        val storedSignature = savedStateHandle.get<String>(DEPOSIT_SIGNATURE_KEY)
        if (storedSignature != null && !storedSignature.startsWith("$localId|")) {
            clearDepositAttempt()
        }
        val storedTermSignature = savedStateHandle.get<String>(TERMINATE_SIGNATURE_KEY)
        if (storedTermSignature != null && !storedTermSignature.startsWith("$localId|")) {
            clearTerminateAttempt()
        }
        savedStateHandle[DETAIL_KEY] = localId
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                detailLocalId = localId,
                detail = null,
                terminationResult = null,
            )
        }
        detailJob = viewModelScope.launch {
            repository.observeTenant(localId).collect { tenant ->
                _uiState.update { it.copy(detail = tenant) }
            }
        }
    }

    fun closeDetail() {
        val current = _uiState.value
        if (current.saving || current.deleting || current.renewing || current.terminating) return
        clearDepositAttempt()
        clearTerminateAttempt()
        detailJob?.cancel()
        savedStateHandle[DETAIL_KEY] = null
        savedStateHandle[TERMINATE_DIALOG_KEY] = false
        _uiState.update {
            it.copy(
                detailLocalId = null,
                detail = null,
                pendingRenewLocalId = null,
                depositSaved = false,
                terminateDialogVisible = false,
                terminationDateError = false,
                terminationRefundAmountError = false,
                terminationResult = null,
            )
        }
    }

    fun deleteTenant(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving || current.renewing) return
        _uiState.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            repository.delete(localId)
                .onSuccess {
                    clearDepositAttempt()
                    detailJob?.cancel()
                    savedStateHandle[DETAIL_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            deleting = false,
                            deleted = true,
                            detailLocalId = null,
                            detail = null,
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(deleting = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun requestDelete(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving || current.renewing) return
        val serverId = current.detail?.takeIf { it.localId == localId }?.serverId
            ?: latestTenants.firstOrNull { it.localId == localId }?.serverId
        _uiState.update {
            it.copy(
                deleteCheckVisible = true,
                deleteCheckLocalId = localId,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = serverId != null,
                error = null,
            )
        }
        if (serverId == null) return
        viewModelScope.launch {
            repository.deleteCheck(serverId)
                .onSuccess { check ->
                    _uiState.update { state ->
                        if (state.deleteCheckLocalId != localId) {
                            state
                        } else {
                            state.copy(deleteCheck = check, deleteCheckLoading = false, deleteCheckError = null)
                        }
                    }
                }
                .onFailure { failure ->
                    _uiState.update { state ->
                        if (state.deleteCheckLocalId != localId) {
                            state
                        } else {
                            state.copy(
                                deleteCheck = null,
                                deleteCheckLoading = false,
                                deleteCheckError = failure as? ApiFailure,
                            )
                        }
                    }
                }
        }
    }

    fun cancelDelete() {
        if (_uiState.value.deleting) return
        _uiState.update {
            it.copy(
                deleteCheckVisible = false,
                deleteCheckLocalId = null,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = false,
            )
        }
    }

    fun confirmDelete() {
        val current = _uiState.value
        val localId = current.deleteCheckLocalId ?: return
        if (current.deleteCheck?.blocked == true) return
        _uiState.update {
            it.copy(
                deleteCheckVisible = false,
                deleteCheckLocalId = null,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = false,
            )
        }
        deleteTenant(localId)
    }

    fun retryConflict(localId: String) {
        if (!_uiState.value.canWrite) return
        viewModelScope.launch {
            repository.retryConflict(localId)
                .onFailure { failure ->
                    _uiState.update { it.copy(error = failure as? ApiFailure) }
                }
        }
    }

    fun discardLocalChange(localId: String) {
        if (!_uiState.value.canWrite) return
        viewModelScope.launch {
            repository.discardLocalChange(localId)
                .onFailure { failure ->
                    _uiState.update { it.copy(error = failure as? ApiFailure) }
                }
        }
    }

    fun requestRenew(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.renewing || current.deleting || current.saving) return
        _uiState.update { it.copy(pendingRenewLocalId = localId, error = null) }
    }

    fun cancelRenew() {
        if (_uiState.value.renewing) return
        _uiState.update { it.copy(pendingRenewLocalId = null) }
    }

    fun confirmRenew() {
        val current = _uiState.value
        val localId = current.pendingRenewLocalId ?: return
        if (!current.canWrite || current.renewing || current.deleting || current.saving) return
        _uiState.update { it.copy(pendingRenewLocalId = null, renewing = true, error = null) }
        viewModelScope.launch {
            repository.renew(localId)
                .onSuccess {
                    _uiState.update { it.copy(renewing = false, renewed = true, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(renewing = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun addDeposit(tenantLocalId: String, draft: SecurityDepositDraft) {
        val current = _uiState.value
        if (!current.canWrite || current.depositSaving || current.deleting || current.saving) return
        val amount = draft.amount.trim().toBigDecimalOrNull()
        val dateValid = DATE_REGEX.matches(draft.date.trim()) &&
            runCatching { LocalDate.parse(draft.date.trim()) }.isSuccess
        if (amount == null || amount <= BigDecimal.ZERO || !dateValid) {
            _uiState.update {
                it.copy(error = ApiFailure.Validation("Importe o fecha del depósito inválidos"))
            }
            return
        }
        _uiState.update { it.copy(depositSaving = true, depositSaved = false, error = null) }
        val signature = listOf(
            tenantLocalId,
            draft.kind.wire,
            amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
            draft.date.trim(),
            draft.paymentType.wire,
            draft.paymentMethod.orEmpty(),
            draft.reference.orEmpty().trim(),
        ).joinToString("|")
        val storedSignature = savedStateHandle.get<String>(DEPOSIT_SIGNATURE_KEY)
        val storedKey = savedStateHandle.get<String>(DEPOSIT_KEY_KEY)
        val key = if (storedSignature == signature && !storedKey.isNullOrBlank()) {
            storedKey
        } else {
            UUID.randomUUID().toString()
        }
        savedStateHandle[DEPOSIT_SIGNATURE_KEY] = signature
        savedStateHandle[DEPOSIT_KEY_KEY] = key
        viewModelScope.launch {
            repository.addDeposit(tenantLocalId, draft, key)
                .onSuccess {
                    clearDepositAttempt()
                    _uiState.update { it.copy(depositSaving = false, depositSaved = true, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(depositSaving = false, depositSaved = false, error = failure as? ApiFailure)
                    }
                }
        }
    }

    fun consumeDepositSaved() {
        _uiState.update { it.copy(depositSaved = false) }
    }

    fun consumeSaved() {
        _uiState.update { it.copy(saved = false) }
    }

    fun consumeDeleted() {
        _uiState.update { it.copy(deleted = false) }
    }

    fun consumeRenewed() {
        _uiState.update { it.copy(renewed = false) }
    }

    fun consumeTerminated() {
        _uiState.update { it.copy(terminated = false) }
    }

    fun openTerminateDialog() {
        val current = _uiState.value
        val tenant = current.detail ?: return
        if (!current.canWrite || current.terminating || current.deleting || current.renewing || current.saving) return
        if (tenant.status != TenantStatus.ACTIVE) return
        val defaultDate = LocalDate.now().toString()
        savedStateHandle[TERMINATE_DIALOG_KEY] = true
        savedStateHandle[TERMINATE_DATE_KEY] = defaultDate
        savedStateHandle[TERMINATE_REFUND_AMOUNT_KEY] = ""
        savedStateHandle[TERMINATE_REFUND_TYPE_KEY] = PaymentType.TRANSFER.wire
        savedStateHandle[TERMINATE_REFUND_REF_KEY] = ""
        savedStateHandle[TERMINATE_NOTES_KEY] = ""
        _uiState.update {
            it.copy(
                terminateDialogVisible = true,
                terminationDate = defaultDate,
                terminationDateError = false,
                terminationRefundAmount = "",
                terminationRefundAmountError = false,
                terminationRefundPaymentType = PaymentType.TRANSFER,
                terminationRefundReference = "",
                terminationNotes = "",
                terminationResult = null,
                error = null,
            )
        }
    }

    fun closeTerminateDialog() {
        if (_uiState.value.terminating) return
        savedStateHandle[TERMINATE_DIALOG_KEY] = false
        _uiState.update {
            it.copy(
                terminateDialogVisible = false,
                terminationDateError = false,
                terminationRefundAmountError = false,
            )
        }
    }

    fun onTerminationDateChange(value: String) {
        savedStateHandle[TERMINATE_DATE_KEY] = value
        _uiState.update { it.copy(terminationDate = value, terminationDateError = false, error = null) }
    }

    fun onTerminationRefundAmountChange(value: String) {
        savedStateHandle[TERMINATE_REFUND_AMOUNT_KEY] = value
        _uiState.update {
            it.copy(terminationRefundAmount = value, terminationRefundAmountError = false, error = null)
        }
    }

    fun fillFullDepositRefund() {
        val balance = _uiState.value.detail?.depositBalance?.trim()?.toBigDecimalOrNull() ?: return
        if (balance <= BigDecimal.ZERO) return
        onTerminationRefundAmountChange(balance.setScale(2, RoundingMode.HALF_UP).toPlainString())
    }

    fun onTerminationRefundPaymentTypeChange(type: PaymentType) {
        savedStateHandle[TERMINATE_REFUND_TYPE_KEY] = type.wire
        _uiState.update { it.copy(terminationRefundPaymentType = type, error = null) }
    }

    fun onTerminationRefundReferenceChange(value: String) {
        val trimmed = value.take(MAX_REFUND_REFERENCE_LENGTH)
        savedStateHandle[TERMINATE_REFUND_REF_KEY] = trimmed
        _uiState.update { it.copy(terminationRefundReference = trimmed, error = null) }
    }

    fun onTerminationNotesChange(value: String) {
        val trimmed = value.take(MAX_TERMINATION_NOTES_LENGTH)
        savedStateHandle[TERMINATE_NOTES_KEY] = trimmed
        _uiState.update { it.copy(terminationNotes = trimmed, error = null) }
    }

    fun submitTermination() {
        val current = _uiState.value
        val tenant = current.detail ?: return
        if (!current.canWrite || current.terminating || current.deleting || current.saving || current.renewing) return
        if (tenant.status != TenantStatus.ACTIVE) return

        val dateTrimmed = current.terminationDate.trim()
        val parsedTermination = if (DATE_REGEX.matches(dateTrimmed)) {
            runCatching { LocalDate.parse(dateTrimmed) }.getOrNull()
        } else {
            null
        }
        val parsedBegin = runCatching { LocalDate.parse(tenant.beginDate) }.getOrNull()
        val dateValid = parsedTermination != null &&
            (parsedBegin == null || !parsedTermination.isBefore(parsedBegin))

        val refundTrimmed = current.terminationRefundAmount.trim()
        val parsedRefund = if (refundTrimmed.isEmpty()) {
            null
        } else {
            refundTrimmed.toBigDecimalOrNull()
        }
        val refundValid = refundTrimmed.isEmpty() || (parsedRefund != null && parsedRefund >= BigDecimal.ZERO)

        if (!dateValid || !refundValid) {
            _uiState.update {
                it.copy(
                    terminationDateError = !dateValid,
                    terminationRefundAmountError = !refundValid,
                )
            }
            return
        }

        if (!networkMonitor.currentOnline()) {
            _uiState.update {
                it.copy(
                    isOnline = false,
                    error = ApiFailure.Validation(
                        DefaultTenantRepository.OFFLINE_TERMINATE_MESSAGE,
                        DefaultTenantRepository.OFFLINE_TERMINATE_CODE,
                    ),
                )
            }
            return
        }

        val scaledRefund = parsedRefund?.setScale(2, RoundingMode.HALF_UP)?.toPlainString()
        val hasPositiveRefund = parsedRefund != null && parsedRefund > BigDecimal.ZERO
        val refundType = if (hasPositiveRefund) current.terminationRefundPaymentType else null
        val refundRef = if (hasPositiveRefund) {
            current.terminationRefundReference.trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val notes = current.terminationNotes.trim().takeIf { it.isNotEmpty() }

        val signature = listOf(
            tenant.localId,
            dateTrimmed,
            scaledRefund.orEmpty(),
            refundType?.wire.orEmpty(),
            refundRef.orEmpty(),
            notes.orEmpty(),
        ).joinToString("|")
        val storedSignature = savedStateHandle.get<String>(TERMINATE_SIGNATURE_KEY)
        val storedKey = savedStateHandle.get<String>(TERMINATE_KEY_KEY)
        val key = if (storedSignature == signature && !storedKey.isNullOrBlank()) {
            storedKey
        } else {
            UUID.randomUUID().toString()
        }
        savedStateHandle[TERMINATE_SIGNATURE_KEY] = signature
        savedStateHandle[TERMINATE_KEY_KEY] = key

        _uiState.update { it.copy(terminating = true, error = null) }
        viewModelScope.launch {
            repository.terminate(
                tenantLocalId = tenant.localId,
                draft = TenantTerminationDraft(
                    terminationDate = dateTrimmed,
                    refundDepositAmount = scaledRefund,
                    refundPaymentType = refundType,
                    refundReference = refundRef,
                    notes = notes,
                ),
                idempotencyKey = key,
            )
                .onSuccess { result ->
                    clearTerminateAttempt()
                    savedStateHandle[TERMINATE_DIALOG_KEY] = false
                    _uiState.update {
                        it.copy(
                            terminating = false,
                            terminated = true,
                            terminateDialogVisible = false,
                            terminationDateError = false,
                            terminationRefundAmountError = false,
                            terminationResult = result,
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(
                            terminating = false,
                            isOnline = networkMonitor.currentOnline(),
                            error = failure as? ApiFailure,
                        )
                    }
                }
        }
    }

    fun consumeTerminationResult() {
        _uiState.update { it.copy(terminationResult = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observeList() {
        listJob?.cancel()
        val state = _uiState.value
        listJob = viewModelScope.launch {
            repository.observeTenants(state.query, state.statusFilter).collect { tenants ->
                latestTenants = tenants
                _uiState.update { current ->
                    current.copy(
                        tenants = applyFiltersAndSort(
                            tenants = tenants,
                            properties = current.properties,
                            buildingFilterId = current.buildingFilterId,
                            order = current.sortOrder,
                        ),
                        loading = false,
                    )
                }
            }
        }
    }

    private fun observeHasData() {
        allJob?.cancel()
        allJob = viewModelScope.launch {
            repository.observeTenants("", null).collect { tenants ->
                _uiState.update { it.copy(hasAnyData = tenants.isNotEmpty()) }
            }
        }
    }

    private fun applyFiltersAndSort(
        tenants: List<Tenant>,
        properties: List<Property>,
        buildingFilterId: Int?,
        order: TenantSortOrder,
    ): List<Tenant> {
        val filtered = if (buildingFilterId == null) {
            tenants
        } else {
            val matchingPropertyIds = properties
                .asSequence()
                .filter { it.parentId == buildingFilterId || it.serverId == buildingFilterId }
                .mapNotNull { it.serverId }
                .toSet()
            tenants.filter { tenant ->
                tenant.properties.any { it.propertyId in matchingPropertyIds }
            }
        }
        return sortTenants(filtered, order)
    }

    private fun sortTenants(tenants: List<Tenant>, order: TenantSortOrder): List<Tenant> = when (order) {
        TenantSortOrder.NAME_ASC -> tenants.sortedWith(
            compareBy<Tenant> { it.name.lowercase(Locale.ROOT) }.thenBy { it.localId },
        )
        TenantSortOrder.NAME_DESC -> tenants.sortedWith(
            compareByDescending<Tenant> { it.name.lowercase(Locale.ROOT) }.thenBy { it.localId },
        )
        TenantSortOrder.END_DATE_ASC -> tenants.sortedWith(
            compareBy<Tenant> { it.endDate }.thenBy { it.name.lowercase(Locale.ROOT) }.thenBy { it.localId },
        )
    }

    private fun openRouteDetail(localId: String?, serverId: Int?) {
        if (serverId == null) {
            localId?.let(::openDetail)
            return
        }
        viewModelScope.launch {
            val resolved = repository.findLocalIdByServerId(serverId) ?: localId ?: return@launch
            openDetail(resolved)
        }
    }

    private fun restoreDetail() {
        val localId = _uiState.value.detailLocalId ?: return
        detailJob = viewModelScope.launch {
            repository.observeTenant(localId).collect { tenant ->
                _uiState.update { it.copy(detail = tenant) }
            }
        }
    }

    private fun restoreForm(): TenantForm =
        savedStateHandle.get<String>(FORM_KEY)
            ?.let { encoded -> runCatching { json.decodeFromString<TenantForm>(encoded) }.getOrNull() }
            ?: TenantForm()

    private fun validate(form: TenantForm): Validation {
        val begin = form.beginDate.trim()
        val end = form.endDate.trim()
        val datesOk = DATE_REGEX.matches(begin) && DATE_REGEX.matches(end) &&
            runCatching { !LocalDate.parse(end).isBefore(LocalDate.parse(begin)) }.getOrDefault(false)
        val vatValue = form.vatRatio.trim().ifEmpty { "0" }.toBigDecimalOrNull()
        val vatOk = vatValue != null && vatValue >= BigDecimal.ZERO && vatValue <= MAX_VAT_RATIO
        val discountOk = form.discount.trim().ifEmpty { "0" }.toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true
        val capitalOk = form.capital.isBlank() ||
            form.capital.trim().toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true
        val depositOk = form.expectedSecurityDeposit.isBlank() ||
            form.expectedSecurityDeposit.trim().toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true
        val contactsOk = form.contacts.none { it.hasNameError() }
        val propertiesOk = form.properties.isNotEmpty() && form.properties.all { property ->
            val id = property.propertyId.trim().toIntOrNull()
            id != null && id > 0
        }
        val rentsOk = form.properties.all { property ->
            (property.rent.trim().ifEmpty { "0" }.toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true) &&
                property.expenses.all { expense ->
                    expense.amount.trim().ifEmpty { "0" }.toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true &&
                        isValidOptionalDate(expense.beginDate) &&
                        isValidOptionalDate(expense.endDate)
                } &&
                isValidOptionalDate(property.entryDate) &&
                isValidOptionalDate(property.exitDate)
        }
        return Validation(
            nameError = form.name.isBlank(),
            leaseError = form.leaseId.trim().toIntOrNull()?.let { it > 0 } != true,
            datesError = !datesOk,
            vatRatioError = !vatOk,
            discountError = !discountOk,
            capitalError = !capitalOk,
            expectedDepositError = !depositOk,
            contactsError = !contactsOk,
            propertiesError = !propertiesOk,
            propertyRentError = !rentsOk,
        )
    }

    private fun isValidOptionalDate(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty()) return true
        return DATE_REGEX.matches(value) && runCatching { LocalDate.parse(value) }.isSuccess
    }

    fun openEmailDialog(tenant: Tenant) {
        if (!_uiState.value.canWriteDocuments) return
        val to = tenant.contacts.firstOrNull { !it.email.isNullOrBlank() }?.email.orEmpty()
        _uiState.update {
            it.copy(
                emailDialogVisible = true,
                emailTo = to,
                emailSubject = "Aviso para ${tenant.name}",
                emailBody = "Hola ${tenant.name}, te enviamos información de tu contrato de alquiler.",
                emailKind = EmailKind.RENT_NOTICE,
                emailTemplateId = null,
                emailDocumentId = null,
                emailSent = false,
                error = null,
            )
        }
    }

    fun closeEmailDialog() {
        if (_uiState.value.emailSending) return
        _uiState.update { it.copy(emailDialogVisible = false) }
    }

    fun onEmailToChange(value: String) {
        _uiState.update { it.copy(emailTo = value, error = null) }
    }

    fun onEmailSubjectChange(value: String) {
        _uiState.update { it.copy(emailSubject = value, error = null) }
    }

    fun onEmailBodyChange(value: String) {
        _uiState.update { it.copy(emailBody = value, error = null) }
    }

    fun onEmailKindChange(kind: EmailKind) {
        _uiState.update { it.copy(emailKind = kind) }
    }

    fun onEmailTemplateSelect(id: Int?) {
        _uiState.update { it.copy(emailTemplateId = id) }
    }

    fun onEmailDocumentSelect(id: Int?) {
        _uiState.update { it.copy(emailDocumentId = id) }
    }

    fun submitEmail(tenant: Tenant) {
        val current = _uiState.value
        if (!current.canWriteDocuments || current.emailSending) return
        val to = current.emailTo.trim()
        if (!EMAIL_REGEX.matches(to)) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Ingresá un correo destinatario válido.")) }
            return
        }
        if (current.emailSubject.trim().isEmpty() || current.emailBody.trim().isEmpty()) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Asunto y mensaje son obligatorios.")) }
            return
        }
        _uiState.update { it.copy(emailSending = true, error = null) }
        viewModelScope.launch {
            emailRepository.send(
                EmailSendRequest(
                    tenantId = tenant.serverId,
                    toEmail = to,
                    subject = current.emailSubject.trim(),
                    body = current.emailBody,
                    templateId = current.emailTemplateId,
                    documentId = current.emailDocumentId,
                    kind = current.emailKind,
                ),
            )
                .onSuccess {
                    _uiState.update {
                        it.copy(emailSending = false, emailDialogVisible = false, emailSent = true)
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(emailSending = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun consumeEmailSent() {
        _uiState.update { it.copy(emailSent = false) }
    }

    fun generateContractSummary() {
        val current = _uiState.value
        val tenant = current.detail ?: return
        val organization = current.organization ?: return
        _uiState.update { it.copy(error = null) }
        viewModelScope.launch {
            pdfRepository.contractSummary(organization, tenant)
                .onSuccess { file -> _uiState.update { it.copy(generatedPdf = file) } }
                .onFailure { failure -> _uiState.update { it.copy(error = failure as? ApiFailure) } }
        }
    }

    fun consumeGeneratedPdf() {
        _uiState.update { it.copy(generatedPdf = null) }
    }

    private fun canWriteDocuments(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.DOCUMENT_WRITE)
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.TENANT_WRITE)
    }

    private fun clearDepositAttempt() {
        savedStateHandle[DEPOSIT_KEY_KEY] = null
        savedStateHandle[DEPOSIT_SIGNATURE_KEY] = null
    }

    private fun clearTerminateAttempt() {
        savedStateHandle[TERMINATE_KEY_KEY] = null
        savedStateHandle[TERMINATE_SIGNATURE_KEY] = null
    }

    private fun TenantsUiState.clearedErrors(): TenantsUiState = copy(
        duplicateWarning = null,
        nameError = false,
        leaseError = false,
        datesError = false,
        vatRatioError = false,
        discountError = false,
        capitalError = false,
        expectedDepositError = false,
        contactsError = false,
        propertiesError = false,
        propertyRentError = false,
    )

    private data class Validation(
        val nameError: Boolean,
        val leaseError: Boolean,
        val datesError: Boolean,
        val vatRatioError: Boolean,
        val discountError: Boolean,
        val capitalError: Boolean,
        val expectedDepositError: Boolean,
        val contactsError: Boolean,
        val propertiesError: Boolean,
        val propertyRentError: Boolean,
    ) {
        val valid: Boolean get() = !nameError && !leaseError && !datesError && !vatRatioError &&
            !discountError && !capitalError && !expectedDepositError && !contactsError &&
            !propertiesError && !propertyRentError
    }

    private companion object {
        const val QUERY_KEY = "tenants_query"
        const val STATUS_KEY = "tenants_status"
        const val BUILDING_FILTER_KEY = "tenants_building_filter"
        const val SORT_KEY = "tenants_sort"
        const val FORM_KEY = "tenant_form"
        const val FORM_VISIBLE_KEY = "tenant_form_visible"
        const val EDITING_KEY = "tenant_editing_local_id"
        const val DETAIL_KEY = "tenant_detail_local_id"
        const val OPEN_LOCAL_ID_KEY = "openLocalId"
        const val OPEN_SERVER_ID_KEY = "openServerId"
        const val DEPOSIT_KEY_KEY = "tenant_deposit_idempotency_key"
        const val DEPOSIT_SIGNATURE_KEY = "tenant_deposit_idempotency_signature"
        const val TERMINATE_DIALOG_KEY = "tenant_terminate_dialog"
        const val TERMINATE_DATE_KEY = "tenant_terminate_date"
        const val TERMINATE_REFUND_AMOUNT_KEY = "tenant_terminate_refund_amount"
        const val TERMINATE_REFUND_TYPE_KEY = "tenant_terminate_refund_type"
        const val TERMINATE_REFUND_REF_KEY = "tenant_terminate_refund_reference"
        const val TERMINATE_NOTES_KEY = "tenant_terminate_notes"
        const val TERMINATE_KEY_KEY = "tenant_terminate_idempotency_key"
        const val TERMINATE_SIGNATURE_KEY = "tenant_terminate_idempotency_signature"
        const val MAX_REFUND_REFERENCE_LENGTH = 120
        const val MAX_TERMINATION_NOTES_LENGTH = 1000
        val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        val MAX_VAT_RATIO = BigDecimal("9999.99")
    }
}
