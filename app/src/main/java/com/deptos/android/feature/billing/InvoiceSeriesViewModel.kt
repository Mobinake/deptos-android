package com.deptos.android.feature.billing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.domain.model.ReceiptSeriesDraft
import com.deptos.android.domain.repository.ReceiptSeriesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InvoiceSeriesUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val series: List<ReceiptSeries> = emptyList(),
    val canManage: Boolean = false,
    val formVisible: Boolean = false,
    val name: String = "",
    val prefix: String = "",
    val initialNumber: String = "1",
    val timbrado: String = "",
    val validFrom: String = "",
    val validUntil: String = "",
    val active: Boolean = false,
    val prefixError: Boolean = false,
    val initialNumberError: Boolean = false,
    val datesError: Boolean = false,
    val rangeError: Boolean = false,
    val saving: Boolean = false,
    val busyId: Int? = null,
    val error: ApiFailure? = null,
    val message: BillingMessage? = null,
)

@HiltViewModel
class InvoiceSeriesViewModel @Inject constructor(
    private val repository: ReceiptSeriesRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        InvoiceSeriesUiState(
            canManage = canManage(auth.state.value),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            name = savedStateHandle[NAME_KEY] ?: "",
            prefix = savedStateHandle[PREFIX_KEY] ?: "",
            initialNumber = savedStateHandle[INITIAL_KEY] ?: "1",
            timbrado = savedStateHandle[TIMBRADO_KEY] ?: "",
            validFrom = savedStateHandle[VALID_FROM_KEY] ?: "",
            validUntil = savedStateHandle[VALID_UNTIL_KEY] ?: "",
            active = savedStateHandle.get<Boolean>(ACTIVE_KEY) == true,
        ),
    )
    val uiState: StateFlow<InvoiceSeriesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.state.collect { state ->
                _uiState.update { it.copy(canManage = canManage(state)) }
            }
        }
        viewModelScope.launch {
            repository.observe().collect { series ->
                _uiState.update { it.copy(series = series, loading = false) }
            }
        }
        refresh()
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repository.refresh()
                .onSuccess { _uiState.update { state -> state.copy(refreshing = false, loading = false) } }
                .onFailure { failure ->
                    _uiState.update { it.copy(refreshing = false, loading = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun openForm() {
        if (!_uiState.value.canManage) return
        savedStateHandle[FORM_VISIBLE_KEY] = true
        _uiState.update { it.copy(formVisible = true, error = null, message = null) }
    }

    fun closeForm() {
        if (_uiState.value.saving) return
        savedStateHandle[FORM_VISIBLE_KEY] = false
        _uiState.update { it.copy(formVisible = false) }
    }

    fun onNameChange(value: String) {
        savedStateHandle[NAME_KEY] = value
        _uiState.update { it.copy(name = value, error = null) }
    }

    fun onPrefixChange(value: String) {
        savedStateHandle[PREFIX_KEY] = value
        _uiState.update { it.copy(prefix = value, prefixError = false, error = null) }
    }

    fun onInitialNumberChange(value: String) {
        savedStateHandle[INITIAL_KEY] = value
        _uiState.update { it.copy(initialNumber = value, initialNumberError = false, error = null) }
    }

    fun onTimbradoChange(value: String) {
        savedStateHandle[TIMBRADO_KEY] = value
        _uiState.update { it.copy(timbrado = value, error = null) }
    }

    fun onValidFromChange(value: String) {
        savedStateHandle[VALID_FROM_KEY] = value
        _uiState.update { it.copy(validFrom = value, datesError = false, rangeError = false, error = null) }
    }

    fun onValidUntilChange(value: String) {
        savedStateHandle[VALID_UNTIL_KEY] = value
        _uiState.update { it.copy(validUntil = value, datesError = false, rangeError = false, error = null) }
    }

    fun onActiveChange(value: Boolean) {
        savedStateHandle[ACTIVE_KEY] = value
        _uiState.update { it.copy(active = value, error = null) }
    }

    fun submit() {
        val state = _uiState.value
        if (!state.canManage || state.saving) return
        val prefix = state.prefix.trim()
        val initial = state.initialNumber.trim().toIntOrNull()
        val from = state.validFrom.trim()
        val until = state.validUntil.trim()
        val prefixOk = prefix.isNotEmpty()
        val initialOk = initial != null && initial in 1..999999999
        val fromOk = from.isEmpty() || isValidDate(from)
        val untilOk = until.isEmpty() || isValidDate(until)
        val datesOk = fromOk && untilOk
        val rangeOk = if (datesOk && from.isNotEmpty() && until.isNotEmpty()) {
            !LocalDate.parse(until).isBefore(LocalDate.parse(from))
        } else {
            true
        }
        if (!prefixOk || !initialOk || !datesOk || !rangeOk) {
            _uiState.update {
                it.copy(
                    prefixError = !prefixOk,
                    initialNumberError = !initialOk,
                    datesError = !datesOk,
                    rangeError = !rangeOk,
                )
            }
            return
        }
        val draft = ReceiptSeriesDraft(
            name = state.name.trim().ifEmpty { null },
            prefix = prefix,
            initialNumber = initial!!,
            timbrado = state.timbrado.trim().ifEmpty { null },
            validFrom = from.ifEmpty { null },
            validUntil = until.ifEmpty { null },
            active = state.active,
        )
        _uiState.update { it.copy(saving = true, error = null, message = null) }
        viewModelScope.launch {
            repository.create(draft)
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    clearFormKeys()
                    _uiState.update {
                        it.copy(
                            saving = false,
                            formVisible = false,
                            name = "",
                            prefix = "",
                            initialNumber = "1",
                            timbrado = "",
                            validFrom = "",
                            validUntil = "",
                            active = false,
                            message = BillingMessage.CREATED,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun toggleActive(series: ReceiptSeries) {
        val state = _uiState.value
        if (!state.canManage || state.busyId != null) return
        _uiState.update { it.copy(busyId = series.id, error = null, message = null) }
        viewModelScope.launch {
            repository.setActive(series.id, !series.active)
                .onSuccess {
                    _uiState.update { it.copy(busyId = null, message = BillingMessage.UPDATED) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(busyId = null, error = failure as? ApiFailure) }
                }
        }
    }

    fun delete(series: ReceiptSeries) {
        val state = _uiState.value
        if (!state.canManage || state.busyId != null) return
        _uiState.update { it.copy(busyId = series.id, error = null, message = null) }
        viewModelScope.launch {
            repository.delete(series.id)
                .onSuccess {
                    _uiState.update { it.copy(busyId = null, message = BillingMessage.DELETED) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(busyId = null, error = failure as? ApiFailure) }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun clearFormKeys() {
        savedStateHandle[NAME_KEY] = ""
        savedStateHandle[PREFIX_KEY] = ""
        savedStateHandle[INITIAL_KEY] = "1"
        savedStateHandle[TIMBRADO_KEY] = ""
        savedStateHandle[VALID_FROM_KEY] = ""
        savedStateHandle[VALID_UNTIL_KEY] = ""
        savedStateHandle[ACTIVE_KEY] = false
    }

    private fun isValidDate(value: String): Boolean =
        DATE_REGEX.matches(value) && runCatching { LocalDate.parse(value) }.isSuccess

    private fun canManage(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.REALM_MANAGE)
    }

    companion object {
        private const val FORM_VISIBLE_KEY = "invoice_series_form_visible"
        private const val NAME_KEY = "invoice_series_name"
        private const val PREFIX_KEY = "invoice_series_prefix"
        private const val INITIAL_KEY = "invoice_series_initial"
        private const val TIMBRADO_KEY = "invoice_series_timbrado"
        private const val VALID_FROM_KEY = "invoice_series_valid_from"
        private const val VALID_UNTIL_KEY = "invoice_series_valid_until"
        private const val ACTIVE_KEY = "invoice_series_active"
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}
