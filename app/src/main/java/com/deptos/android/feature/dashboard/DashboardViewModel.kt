package com.deptos.android.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.DashboardRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.SearchRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OpenTenantRequest(
    val localId: String?,
    val serverId: Int? = null,
)

data class DashboardUiState(
    val loading: Boolean = true,
    val contracts: List<ContractNearRenewal> = emptyList(),
    val summary: DashboardSummary? = null,
    val summaryLoading: Boolean = true,
    val todos: List<DashboardTodo> = emptyList(),
    val pendingOps: Int = 0,
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val refreshing: Boolean = false,
    val canWrite: Boolean = false,
    val pendingRenew: ContractNearRenewal? = null,
    val renewing: Boolean = false,
    val renewedTenantName: String? = null,
    val refreshError: ApiFailure? = null,
    val renewalError: ApiFailure? = null,
    val openTenantRequest: OpenTenantRequest? = null,
) {
    val error: ApiFailure? get() = renewalError ?: refreshError
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val tenantRepository: TenantRepository,
    private val dashboardRepository: DashboardRepository,
    private val realmRepository: RealmRepository,
    private val auth: AuthGateway,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DashboardUiState(canWrite = canWrite(auth.state.value)))
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()
    private var openTenantLookupJob: Job? = null
    private var openTenantSelection = 0L

    init {
        viewModelScope.launch {
            searchRepository.observeNearRenewal(DAYS).collect { contracts ->
                _uiState.update { it.copy(contracts = contracts, loading = false) }
            }
        }
        viewModelScope.launch {
            dashboardRepository.observeSummary().collect { summary ->
                _uiState.update { it.copy(summary = summary, summaryLoading = false) }
            }
        }
        viewModelScope.launch {
            dashboardRepository.observeTodos().collect { todos ->
                _uiState.update { it.copy(todos = todos) }
            }
        }
        viewModelScope.launch {
            dashboardRepository.observePendingOps().collect { count ->
                _uiState.update { it.copy(pendingOps = count) }
            }
        }
        viewModelScope.launch {
            realmRepository.observe().collect { org ->
                val symbol = org?.currencySymbol?.takeIf { it.isNotBlank() }
                    ?: Organization.DEFAULT_CURRENCY_SYMBOL
                _uiState.update { it.copy(currencySymbol = symbol) }
            }
        }
        viewModelScope.launch {
            auth.state.collect { state ->
                val allowed = canWrite(state)
                _uiState.update { it.copy(canWrite = allowed) }
            }
        }
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, refreshError = null) }
        viewModelScope.launch {
            val nearResult = searchRepository.refreshNearRenewal(DAYS)
            nearResult.onSuccess { contracts ->
                _uiState.update { it.copy(contracts = contracts, loading = false) }
            }
            val summaryResult = dashboardRepository.refreshSummary(DAYS)
            val todosResult = dashboardRepository.refreshTodos()
            val failure = nearResult.exceptionOrNull() as? ApiFailure
                ?: summaryResult.exceptionOrNull() as? ApiFailure
                ?: todosResult.exceptionOrNull() as? ApiFailure
            _uiState.update {
                it.copy(
                    refreshing = false,
                    loading = false,
                    summaryLoading = false,
                    refreshError = failure,
                )
            }
        }
    }

    fun requestRenew(contract: ContractNearRenewal) {
        val current = _uiState.value
        if (!current.canWrite || current.renewing) return
        if (contract.tenantLocalId.isNullOrBlank()) return
        _uiState.update {
            it.copy(pendingRenew = contract, renewedTenantName = null, renewalError = null)
        }
    }

    fun cancelRenew() {
        if (_uiState.value.renewing) return
        _uiState.update { it.copy(pendingRenew = null) }
    }

    fun confirmRenew() {
        val current = _uiState.value
        val contract = current.pendingRenew ?: return
        if (!current.canWrite || current.renewing) return
        val localId = contract.tenantLocalId
        if (localId.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    pendingRenew = null,
                    renewalError = ApiFailure.NotFound("El inquilino no está disponible localmente"),
                )
            }
            return
        }
        _uiState.update { it.copy(pendingRenew = null, renewing = true, renewalError = null) }
        viewModelScope.launch {
            tenantRepository.renew(localId)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            renewing = false,
                            renewalError = null,
                            renewedTenantName = contract.tenantName,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(renewing = false, renewalError = failure as? ApiFailure)
                    }
                }
        }
    }

    fun openTenant(contract: ContractNearRenewal) {
        openTenantLookupJob?.cancel()
        openTenantLookupJob = null
        val selection = ++openTenantSelection
        _uiState.update { it.copy(openTenantRequest = null) }
        val directLocalId = contract.tenantLocalId?.takeIf { it.isNotBlank() }
        if (directLocalId != null) {
            _uiState.update {
                it.copy(openTenantRequest = OpenTenantRequest(localId = directLocalId))
            }
            return
        }
        val serverId = contract.tenantServerId
        if (serverId == null) {
            _uiState.update { it.copy(openTenantRequest = OpenTenantRequest(localId = null)) }
            return
        }
        openTenantLookupJob = viewModelScope.launch {
            val localId = tenantRepository.findLocalIdByServerId(serverId)
            if (selection != openTenantSelection) return@launch
            _uiState.update {
                it.copy(
                    openTenantRequest = OpenTenantRequest(
                        localId = localId,
                        serverId = serverId,
                    ),
                )
            }
        }
    }

    fun consumeOpenTenant() {
        openTenantSelection += 1
        openTenantLookupJob?.cancel()
        openTenantLookupJob = null
        _uiState.update { it.copy(openTenantRequest = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(refreshError = null, renewalError = null) }
    }

    fun clearRenewed() {
        _uiState.update { it.copy(renewedTenantName = null) }
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.TENANT_WRITE)
    }

    private companion object {
        const val DAYS = 7
    }
}
