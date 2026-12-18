package com.deptos.android.feature.billing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.PaymentMethodRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BillingMessage {
    CREATED,
    UPDATED,
    DELETED,
}

data class PaymentMethodsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val methods: List<PaymentMethod> = emptyList(),
    val canManage: Boolean = false,
    val name: String = "",
    val code: String = "",
    val nameError: Boolean = false,
    val saving: Boolean = false,
    val busyId: Int? = null,
    val error: ApiFailure? = null,
    val message: BillingMessage? = null,
)

@HiltViewModel
class PaymentMethodsViewModel @Inject constructor(
    private val repository: PaymentMethodRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        PaymentMethodsUiState(
            canManage = canManage(auth.state.value),
            name = savedStateHandle[NAME_KEY] ?: "",
            code = savedStateHandle[CODE_KEY] ?: "",
        ),
    )
    val uiState: StateFlow<PaymentMethodsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.state.collect { state ->
                _uiState.update { it.copy(canManage = canManage(state)) }
            }
        }
        viewModelScope.launch {
            repository.observe().collect { methods ->
                _uiState.update { it.copy(methods = methods, loading = false) }
            }
        }
        refresh()
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repository.refresh(includeInactive = true)
                .onSuccess { _uiState.update { state -> state.copy(refreshing = false, loading = false) } }
                .onFailure { failure ->
                    _uiState.update { it.copy(refreshing = false, loading = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun onNameChange(value: String) {
        savedStateHandle[NAME_KEY] = value
        _uiState.update { it.copy(name = value, nameError = false, error = null) }
    }

    fun onCodeChange(value: String) {
        val trimmed = value.lowercase()
        savedStateHandle[CODE_KEY] = trimmed
        _uiState.update { it.copy(code = trimmed, error = null) }
    }

    fun create() {
        val state = _uiState.value
        if (!state.canManage || state.saving) return
        val name = state.name.trim()
        if (name.isEmpty()) {
            _uiState.update { it.copy(nameError = true) }
            return
        }
        val code = state.code.trim().ifEmpty { null }
        _uiState.update { it.copy(saving = true, nameError = false, error = null, message = null) }
        viewModelScope.launch {
            repository.create(name = name, code = code)
                .onSuccess {
                    savedStateHandle[NAME_KEY] = ""
                    savedStateHandle[CODE_KEY] = ""
                    _uiState.update {
                        it.copy(
                            saving = false,
                            name = "",
                            code = "",
                            message = BillingMessage.CREATED,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun toggleActive(method: PaymentMethod) {
        val state = _uiState.value
        if (!state.canManage || state.busyId != null) return
        _uiState.update { it.copy(busyId = method.id, error = null, message = null) }
        viewModelScope.launch {
            repository.update(id = method.id, active = !method.active)
                .onSuccess {
                    _uiState.update { it.copy(busyId = null, message = BillingMessage.UPDATED) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(busyId = null, error = failure as? ApiFailure) }
                }
        }
    }

    fun delete(method: PaymentMethod) {
        val state = _uiState.value
        if (!state.canManage || state.busyId != null) return
        _uiState.update { it.copy(busyId = method.id, error = null, message = null) }
        viewModelScope.launch {
            repository.delete(method.id)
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

    private fun canManage(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.REALM_MANAGE)
    }

    companion object {
        private const val NAME_KEY = "payment_methods_name"
        private const val CODE_KEY = "payment_methods_code"
    }
}
