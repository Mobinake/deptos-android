package com.deptos.android.feature.tenants

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class TenantsUiState(
    val loading: Boolean = true,
    val tenants: List<Tenant> = emptyList(),
    val query: String = "",
    val statusFilter: TenantStatus? = null,
    val canWrite: Boolean = false,
    val leases: List<Lease> = emptyList(),
    val properties: List<Property> = emptyList(),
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
    val renewing: Boolean = false,
    val pendingRenewLocalId: String? = null,
    val depositSaving: Boolean = false,
    val error: ApiFailure? = null,
)

@HiltViewModel
class TenantsViewModel @Inject constructor(
    private val repository: TenantRepository,
    private val leaseRepository: LeaseRepository,
    private val propertyRepository: PropertyRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
    private val json: Json,
) : ViewModel() {
    private var listJob: Job? = null
    private var detailJob: Job? = null

    private val _uiState = MutableStateFlow(
        TenantsUiState(
            query = savedStateHandle[QUERY_KEY] ?: "",
            statusFilter = savedStateHandle.get<String>(STATUS_KEY)?.let(TenantStatus::fromWire),
            canWrite = canWrite(auth.state.value),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            editingLocalId = savedStateHandle[EDITING_KEY],
            form = restoreForm(),
            detailLocalId = savedStateHandle[DETAIL_KEY],
        ),
    )
    val uiState: StateFlow<TenantsUiState> = _uiState.asStateFlow()

    init {
        observeList()
        viewModelScope.launch {
            auth.state.collect { state ->
                val allowed = canWrite(state)
                _uiState.update { it.copy(canWrite = allowed) }
            }
        }
        val openLocalId = savedStateHandle.get<String>(OPEN_LOCAL_ID_KEY)?.takeIf { it.isNotBlank() }
        if (openLocalId != null) {
            savedStateHandle[OPEN_LOCAL_ID_KEY] = null
            openDetail(openLocalId)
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
                _uiState.update { it.copy(properties = properties) }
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

    fun openCreateForm() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        clearDepositAttempt()
        val form = TenantForm()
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
        if (current.saving || current.deleting) return
        val storedSignature = savedStateHandle.get<String>(DEPOSIT_SIGNATURE_KEY)
        if (storedSignature != null && !storedSignature.startsWith("$localId|")) {
            clearDepositAttempt()
        }
        savedStateHandle[DETAIL_KEY] = localId
        detailJob?.cancel()
        _uiState.update { it.copy(detailLocalId = localId, detail = null) }
        detailJob = viewModelScope.launch {
            repository.observeTenant(localId).collect { tenant ->
                _uiState.update { it.copy(detail = tenant) }
            }
        }
    }

    fun closeDetail() {
        val current = _uiState.value
        if (current.saving || current.deleting || current.renewing) return
        clearDepositAttempt()
        detailJob?.cancel()
        savedStateHandle[DETAIL_KEY] = null
        _uiState.update { it.copy(detailLocalId = null, detail = null, pendingRenewLocalId = null) }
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

    fun retryConflict(localId: String) {
        if (!_uiState.value.canWrite) return
        viewModelScope.launch {
            repository.retryConflict(localId)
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
        val key = renewKeyFor(localId)
        _uiState.update { it.copy(pendingRenewLocalId = null, renewing = true, error = null) }
        viewModelScope.launch {
            repository.renew(localId, key)
                .onSuccess {
                    clearRenewKey(localId)
                    _uiState.update { it.copy(renewing = false, error = null) }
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
        _uiState.update { it.copy(depositSaving = true, error = null) }
        val signature = listOf(
            tenantLocalId,
            draft.kind.wire,
            amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
            draft.date.trim(),
            draft.paymentType.wire,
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
                    _uiState.update { it.copy(depositSaving = false, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(depositSaving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observeList() {
        listJob?.cancel()
        val state = _uiState.value
        listJob = viewModelScope.launch {
            repository.observeTenants(state.query, state.statusFilter).collect { tenants ->
                _uiState.update { it.copy(tenants = tenants, loading = false) }
            }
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
        val contactsOk = form.contacts.none { it.name.isBlank() }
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

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.TENANT_WRITE)
    }

    private fun clearDepositAttempt() {
        savedStateHandle[DEPOSIT_KEY_KEY] = null
        savedStateHandle[DEPOSIT_SIGNATURE_KEY] = null
    }

    private fun renewKeyFor(localId: String): String {
        val key = RENEW_KEY_PREFIX + localId
        val stored = savedStateHandle.get<String>(key)
        if (!stored.isNullOrBlank()) return stored
        return UUID.randomUUID().toString().also { savedStateHandle[key] = it }
    }

    private fun clearRenewKey(localId: String) {
        savedStateHandle[RENEW_KEY_PREFIX + localId] = null
    }

    private fun TenantsUiState.clearedErrors(): TenantsUiState = copy(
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
        const val FORM_KEY = "tenant_form"
        const val FORM_VISIBLE_KEY = "tenant_form_visible"
        const val EDITING_KEY = "tenant_editing_local_id"
        const val DETAIL_KEY = "tenant_detail_local_id"
        const val OPEN_LOCAL_ID_KEY = "openLocalId"
        const val DEPOSIT_KEY_KEY = "tenant_deposit_idempotency_key"
        const val DEPOSIT_SIGNATURE_KEY = "tenant_deposit_idempotency_signature"
        const val RENEW_KEY_PREFIX = "tenant_renew_idempotency_key_"
        val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        val MAX_VAT_RATIO = BigDecimal("9999.99")
    }
}
