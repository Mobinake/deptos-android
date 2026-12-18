package com.deptos.android.feature.organization

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.repository.RealmRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class OrganizationUiState(
    val loading: Boolean = true,
    val form: OrganizationForm = OrganizationForm(),
    val canEdit: Boolean = false,
    val hasChanges: Boolean = false,
    val saving: Boolean = false,
    val error: ApiFailure? = null,
    val saved: Boolean = false,
)

@HiltViewModel
class OrganizationViewModel @Inject constructor(
    private val realmRepository: RealmRepository,
    private val auth: AuthGateway,
    private val json: Json,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        OrganizationUiState(
            form = restoreForm(),
            canEdit = canEdit(),
            hasChanges = isDirty(),
        ),
    )
    val uiState: StateFlow<OrganizationUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        _uiState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            realmRepository.refresh()
                .onSuccess { organization ->
                    if (!isDirty()) {
                        applyForm(organization.toForm())
                    } else {
                        _uiState.update { it.copy(loading = false, error = null) }
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(loading = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun onFormChange(form: OrganizationForm) {
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[DIRTY_KEY] = true
        _uiState.update { it.copy(form = form, hasChanges = true, saved = false, error = null) }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canEdit || current.saving || current.loading) return

        _uiState.update { it.copy(saving = true, error = null, saved = false) }
        viewModelScope.launch {
            realmRepository.update(current.form.toPatch())
                .onSuccess { organization ->
                    applyForm(organization.toForm())
                    _uiState.update { it.copy(saving = false, saved = true, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun consumeSaved() {
        _uiState.update { it.copy(saved = false) }
    }

    fun discardChanges() {
        val baseline = restoreBaselineForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(baseline)
        savedStateHandle[DIRTY_KEY] = false
        _uiState.update { it.copy(form = baseline, hasChanges = false, error = null, saved = false) }
    }

    private fun applyForm(form: OrganizationForm) {
        val encoded = json.encodeToString(form)
        savedStateHandle[SAVED_FORM_KEY] = encoded
        savedStateHandle[FORM_KEY] = encoded
        savedStateHandle[DIRTY_KEY] = false
        _uiState.update { it.copy(form = form, hasChanges = false, loading = false, canEdit = canEdit()) }
    }

    private fun restoreBaselineForm(): OrganizationForm = savedStateHandle.get<String>(SAVED_FORM_KEY)
        ?.let { encoded -> runCatching { json.decodeFromString<OrganizationForm>(encoded) }.getOrNull() }
        ?: OrganizationForm()

    private fun restoreForm(): OrganizationForm = savedStateHandle.get<String>(FORM_KEY)
        ?.let { encoded -> runCatching { json.decodeFromString<OrganizationForm>(encoded) }.getOrNull() }
        ?: OrganizationForm()

    private fun isDirty(): Boolean = savedStateHandle.get<Boolean>(DIRTY_KEY) == true

    private fun canEdit(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.REALM_MANAGE)
    }

    private companion object {
        const val FORM_KEY = "organization_form"
        const val SAVED_FORM_KEY = "organization_saved_form"
        const val DIRTY_KEY = "organization_form_dirty"
    }
}
