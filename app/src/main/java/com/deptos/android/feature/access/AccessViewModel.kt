package com.deptos.android.feature.access

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.RealmRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccessUiState(
    val loading: Boolean = true,
    val members: List<OrganizationMember> = emptyList(),
    val canManage: Boolean = false,
    val error: ApiFailure? = null,
    val email: String = "",
    val firstname: String = "",
    val lastname: String = "",
    val password: String = "",
    val adding: Boolean = false,
    val addError: ApiFailure? = null,
    val addMissingFields: Boolean = false,
    val removingId: Int? = null,
    val pendingRemoveId: Int? = null,
    val added: Boolean = false,
    val removed: Boolean = false,
)

@HiltViewModel
class AccessViewModel @Inject constructor(
    private val realmRepository: RealmRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        AccessUiState(
            canManage = canManage(),
            email = savedStateHandle.get<String>(EMAIL_KEY) ?: "",
            firstname = savedStateHandle.get<String>(FIRSTNAME_KEY) ?: "",
            lastname = savedStateHandle.get<String>(LASTNAME_KEY) ?: "",
        ),
    )
    val uiState: StateFlow<AccessUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        _uiState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            realmRepository.members()
                .onSuccess { members ->
                    _uiState.update { it.copy(loading = false, members = members, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(loading = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun onEmailChange(value: String) {
        if (_uiState.value.adding) return
        savedStateHandle[EMAIL_KEY] = value
        _uiState.update { it.copy(email = value, addError = null, addMissingFields = false, added = false) }
    }

    fun onFirstnameChange(value: String) {
        if (_uiState.value.adding) return
        savedStateHandle[FIRSTNAME_KEY] = value
        _uiState.update { it.copy(firstname = value, addError = null, addMissingFields = false, added = false) }
    }

    fun onLastnameChange(value: String) {
        if (_uiState.value.adding) return
        savedStateHandle[LASTNAME_KEY] = value
        _uiState.update { it.copy(lastname = value, addError = null, addMissingFields = false, added = false) }
    }

    fun onPasswordChange(value: String) {
        if (_uiState.value.adding) return
        _uiState.update { it.copy(password = value, addError = null, addMissingFields = false, added = false) }
    }

    fun addMember() {
        val current = _uiState.value
        if (!current.canManage || current.adding) return
        if (listOf(current.email, current.firstname, current.lastname, current.password).any { it.isBlank() }) {
            _uiState.update { it.copy(addMissingFields = true) }
            return
        }

        _uiState.update { it.copy(adding = true, addError = null, added = false) }
        viewModelScope.launch {
            val result = realmRepository.addMember(
                NewMember(
                    email = current.email,
                    firstname = current.firstname,
                    lastname = current.lastname,
                    password = current.password,
                ),
            )
            _uiState.update { state ->
                if (result.isSuccess) {
                    savedStateHandle[EMAIL_KEY] = ""
                    savedStateHandle[FIRSTNAME_KEY] = ""
                    savedStateHandle[LASTNAME_KEY] = ""
                    state.copy(
                        adding = false,
                        email = "",
                        firstname = "",
                        lastname = "",
                        password = "",
                        added = true,
                        addError = null,
                    )
                } else {
                    state.copy(adding = false, addError = result.exceptionOrNull() as? ApiFailure)
                }
            }
            if (result.isSuccess) load()
        }
    }

    fun requestRemoveMember(userId: Int) {
        val current = _uiState.value
        if (!current.canManage || current.removingId != null) return
        _uiState.update { it.copy(pendingRemoveId = userId) }
    }

    fun cancelRemoveMember() {
        _uiState.update { it.copy(pendingRemoveId = null) }
    }

    fun confirmRemoveMember() {
        val userId = _uiState.value.pendingRemoveId ?: return
        _uiState.update { it.copy(pendingRemoveId = null) }
        removeMember(userId)
    }

    fun removeMember(userId: Int) {
        val current = _uiState.value
        if (!current.canManage || current.removingId != null) return

        _uiState.update { it.copy(removingId = userId, removed = false, error = null) }
        viewModelScope.launch {
            realmRepository.removeMember(userId)
                .onSuccess {
                    _uiState.update { it.copy(removingId = null, removed = true) }
                    load()
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(removingId = null, error = failure as? ApiFailure) }
                }
        }
    }

    fun consumeAdded() {
        _uiState.update { it.copy(added = false) }
    }

    fun consumeRemoved() {
        _uiState.update { it.copy(removed = false) }
    }

    private fun canManage(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.REALM_MANAGE_MEMBERS)
    }

    private companion object {
        const val EMAIL_KEY = "member_email"
        const val FIRSTNAME_KEY = "member_firstname"
        const val LASTNAME_KEY = "member_lastname"
    }
}
