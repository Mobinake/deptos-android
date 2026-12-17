package com.deptos.android.feature.leases

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.LeaseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class LeasesUiState(
    val loading: Boolean = true,
    val leases: List<Lease> = emptyList(),
    val activeOnly: Boolean = false,
    val canWrite: Boolean = false,
    val formVisible: Boolean = false,
    val editingLocalId: String? = null,
    val form: LeaseForm = LeaseForm(),
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val termsError: Boolean = false,
    val deleting: Boolean = false,
    val error: ApiFailure? = null,
)

@HiltViewModel
class LeasesViewModel @Inject constructor(
    private val repository: LeaseRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
    private val json: Json,
) : ViewModel() {
    private var listJob: Job? = null

    private val _uiState = MutableStateFlow(
        LeasesUiState(
            activeOnly = savedStateHandle.get<Boolean>(ACTIVE_KEY) == true,
            canWrite = canWrite(),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            editingLocalId = savedStateHandle[EDITING_KEY],
            form = restoreForm(),
        ),
    )
    val uiState: StateFlow<LeasesUiState> = _uiState.asStateFlow()

    init {
        observeList()
        openRouteLease()
    }

    fun onActiveOnlyChange(value: Boolean) {
        savedStateHandle[ACTIVE_KEY] = value
        _uiState.update { it.copy(activeOnly = value) }
        observeList()
    }

    fun openCreateForm() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = LeaseForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = null,
                nameError = false,
                termsError = false,
                error = null,
            )
        }
    }

    fun openEditForm(lease: Lease) {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = lease.toForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = lease.localId
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = lease.localId,
                nameError = false,
                termsError = false,
                error = null,
            )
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
                form = LeaseForm(),
                nameError = false,
                termsError = false,
                error = null,
            )
        }
    }

    fun onFormChange(form: LeaseForm) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        _uiState.update {
            it.copy(form = form, nameError = false, termsError = false, error = null)
        }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val nameError = current.form.name.isBlank()
        val terms = current.form.numberOfTerms.trim().toIntOrNull()
        val termsError = terms == null || terms !in TERMS_RANGE
        if (nameError || termsError) {
            _uiState.update { it.copy(nameError = nameError, termsError = termsError) }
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
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            formVisible = false,
                            editingLocalId = null,
                            form = LeaseForm(),
                            nameError = false,
                            termsError = false,
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun deleteLease(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving) return
        _uiState.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            repository.delete(localId)
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    savedStateHandle[EDITING_KEY] = null
                    savedStateHandle[FORM_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            deleting = false,
                            formVisible = false,
                            editingLocalId = null,
                            form = LeaseForm(),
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

    private fun observeList() {
        listJob?.cancel()
        val active = _uiState.value.activeOnly.takeIf { it }
        listJob = viewModelScope.launch {
            repository.observeLeases(active).collect { leases ->
                _uiState.update { it.copy(leases = leases, loading = false) }
            }
        }
    }

    private fun openRouteLease() {
        val localId = savedStateHandle.get<String>(OPEN_LOCAL_ID_KEY)?.takeIf { it.isNotBlank() }
        val serverId = savedStateHandle.get<Int>(OPEN_SERVER_ID_KEY)
        if (localId == null && serverId == null) return
        savedStateHandle[OPEN_LOCAL_ID_KEY] = null
        savedStateHandle[OPEN_SERVER_ID_KEY] = null
        viewModelScope.launch {
            val resolved = serverId?.let { repository.findLocalIdByServerId(it) } ?: localId ?: return@launch
            val lease = repository.observeLease(resolved).first() ?: return@launch
            openLeaseDetail(lease)
        }
    }

    private fun openLeaseDetail(lease: Lease) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        val form = lease.toForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = lease.localId
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = lease.localId,
                nameError = false,
                termsError = false,
                error = null,
            )
        }
    }

    private fun restoreForm(): LeaseForm =
        savedStateHandle.get<String>(FORM_KEY)
            ?.let { encoded -> runCatching { json.decodeFromString<LeaseForm>(encoded) }.getOrNull() }
            ?: LeaseForm()

    private fun canWrite(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.LEASE_WRITE)
    }

    private companion object {
        const val ACTIVE_KEY = "leases_active_only"
        const val FORM_KEY = "lease_form"
        const val FORM_VISIBLE_KEY = "lease_form_visible"
        const val EDITING_KEY = "lease_editing_local_id"
        const val OPEN_LOCAL_ID_KEY = "openLocalId"
        const val OPEN_SERVER_ID_KEY = "openServerId"
        val TERMS_RANGE = 1..1200
    }
}
