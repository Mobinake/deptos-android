package com.deptos.android.feature.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.SearchRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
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
    val refreshing: Boolean = false,
    val canWrite: Boolean = false,
    val pendingRenew: ContractNearRenewal? = null,
    val renewing: Boolean = false,
    val renewedTenantName: String? = null,
    val error: ApiFailure? = null,
    val openTenantRequest: OpenTenantRequest? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val tenantRepository: TenantRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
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
            auth.state.collect { state ->
                val allowed = canWrite(state)
                _uiState.update { it.copy(canWrite = allowed) }
            }
        }
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            searchRepository.refreshNearRenewal(DAYS)
                .onSuccess { contracts ->
                    _uiState.update {
                        it.copy(contracts = contracts, refreshing = false, loading = false, error = null)
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(refreshing = false, error = failure as? ApiFailure)
                    }
                }
        }
    }

    fun requestRenew(contract: ContractNearRenewal) {
        val current = _uiState.value
        if (!current.canWrite || current.renewing) return
        _uiState.update {
            it.copy(pendingRenew = contract, renewedTenantName = null, error = null)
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
        if (localId == null) {
            _uiState.update {
                it.copy(
                    pendingRenew = null,
                    error = ApiFailure.NotFound("El inquilino no está disponible localmente"),
                )
            }
            return
        }
        val key = renewKeyFor(localId)
        _uiState.update { it.copy(pendingRenew = null, renewing = true, error = null) }
        viewModelScope.launch {
            tenantRepository.renew(localId, key)
                .onSuccess {
                    clearRenewKey(localId)
                    _uiState.update {
                        it.copy(
                            renewing = false,
                            error = null,
                            renewedTenantName = contract.tenantName,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(renewing = false, error = failure as? ApiFailure)
                    }
                }
        }
    }

    fun openTenant(contract: ContractNearRenewal) {
        openTenantLookupJob?.cancel()
        openTenantLookupJob = null
        val selection = ++openTenantSelection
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
        _uiState.update { it.copy(error = null) }
    }

    fun clearRenewed() {
        _uiState.update { it.copy(renewedTenantName = null) }
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.TENANT_WRITE)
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

    private companion object {
        const val DAYS = 7
        const val RENEW_KEY_PREFIX = "dashboard_renew_idempotency_key_"
    }
}
