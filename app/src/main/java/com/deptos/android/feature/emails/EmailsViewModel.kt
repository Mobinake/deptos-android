package com.deptos.android.feature.emails

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.repository.EmailRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EmailsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val emails: List<EmailLog> = emptyList(),
    val tenantId: Int? = null,
    val tenantName: String? = null,
    val error: ApiFailure? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EmailsViewModel @Inject constructor(
    private val repository: EmailRepository,
) : ViewModel() {
    private val tenantFlow = MutableStateFlow<Int?>(null)
    private val _uiState = MutableStateFlow(EmailsUiState())
    val uiState: StateFlow<EmailsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            tenantFlow
                .flatMapLatest { tenantId -> repository.observeEmails(tenantId) }
                .collect { emails ->
                    _uiState.update { it.copy(emails = emails, loading = false) }
                }
        }
        refresh()
    }

    fun setTenant(tenantId: Int?, tenantName: String?) {
        if (_uiState.value.tenantId == tenantId && _uiState.value.tenantName == tenantName) return
        _uiState.update { it.copy(tenantId = tenantId, tenantName = tenantName) }
        tenantFlow.value = tenantId
        refresh()
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repository.refresh(tenantId = _uiState.value.tenantId)
                .onSuccess { _uiState.update { it.copy(refreshing = false) } }
                .onFailure { failure ->
                    _uiState.update { it.copy(refreshing = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
