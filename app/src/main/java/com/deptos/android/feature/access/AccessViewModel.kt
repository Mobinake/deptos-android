package com.deptos.android.feature.access

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.MemberUpdate
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.RealmRole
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
    val showInactive: Boolean = false,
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
    val editingId: Int? = null,
    val editFirstname: String = "",
    val editLastname: String = "",
    val editEmail: String = "",
    val editing: Boolean = false,
    val editError: ApiFailure? = null,
    val editMissingFields: Boolean = false,
    val editEmailInvalid: Boolean = false,
    val updated: Boolean = false,
    val resetId: Int? = null,
    val resetPass: String = "",
    val resetConfirm: String = "",
    val resetting: Boolean = false,
    val resetError: ApiFailure? = null,
    val resetTooShort: Boolean = false,
    val resetMismatch: Boolean = false,
    val resetDone: Boolean = false,
    val pendingToggleId: Int? = null,
    val togglingId: Int? = null,
    val activated: Boolean = false,
    val deactivated: Boolean = false,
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
        val includeInactive = _uiState.value.showInactive
        viewModelScope.launch {
            realmRepository.members(includeInactive)
                .onSuccess { members ->
                    _uiState.update { it.copy(loading = false, members = members, error = null) }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(loading = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun onShowInactiveChange(include: Boolean) {
        val current = _uiState.value
        if (current.showInactive == include || current.loading) return
        _uiState.update { it.copy(showInactive = include) }
        load()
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

    fun requestEditMember(userId: Int) {
        val current = _uiState.value
        if (!current.canManage || current.editing || current.removingId != null) return
        val member = current.members.firstOrNull { it.id == userId } ?: return
        if (member.role == RealmRole.OWNER) return
        _uiState.update {
            it.copy(
                editingId = member.id,
                editFirstname = member.firstname,
                editLastname = member.lastname,
                editEmail = member.email,
                editError = null,
                editMissingFields = false,
                editEmailInvalid = false,
                updated = false,
            )
        }
    }

    fun onEditFirstnameChange(value: String) {
        if (_uiState.value.editing) return
        _uiState.update {
            it.copy(editFirstname = value, editError = null, editMissingFields = false, updated = false)
        }
    }

    fun onEditLastnameChange(value: String) {
        if (_uiState.value.editing) return
        _uiState.update {
            it.copy(editLastname = value, editError = null, editMissingFields = false, updated = false)
        }
    }

    fun onEditEmailChange(value: String) {
        if (_uiState.value.editing) return
        _uiState.update {
            it.copy(
                editEmail = value,
                editError = null,
                editMissingFields = false,
                editEmailInvalid = false,
                updated = false,
            )
        }
    }

    fun cancelEditMember() {
        if (_uiState.value.editing) return
        _uiState.update {
            it.copy(
                editingId = null,
                editError = null,
                editMissingFields = false,
                editEmailInvalid = false,
            )
        }
    }

    fun confirmEditMember() {
        val current = _uiState.value
        val userId = current.editingId ?: return
        if (!current.canManage || current.editing) return
        if (listOf(current.editFirstname, current.editLastname, current.editEmail).any { it.isBlank() }) {
            _uiState.update { it.copy(editMissingFields = true) }
            return
        }
        val email = current.editEmail.trim()
        if (!EMAIL_REGEX.matches(email)) {
            _uiState.update { it.copy(editEmailInvalid = true) }
            return
        }

        _uiState.update { it.copy(editing = true, editError = null, updated = false) }
        viewModelScope.launch {
            realmRepository.updateMember(
                userId,
                MemberUpdate(
                    firstname = current.editFirstname.trim(),
                    lastname = current.editLastname.trim(),
                    email = email,
                ),
            ).onSuccess {
                _uiState.update { it.copy(editing = false, editingId = null, updated = true, editError = null) }
                load()
            }.onFailure { failure ->
                _uiState.update { it.copy(editing = false, editError = failure as? ApiFailure) }
            }
        }
    }

    fun requestResetMemberPassword(userId: Int) {
        val current = _uiState.value
        if (!current.canManage || current.resetting || current.removingId != null) return
        val member = current.members.firstOrNull { it.id == userId } ?: return
        if (member.role == RealmRole.OWNER) return
        _uiState.update {
            it.copy(
                resetId = member.id,
                resetPass = "",
                resetConfirm = "",
                resetError = null,
                resetTooShort = false,
                resetMismatch = false,
                resetDone = false,
            )
        }
    }

    fun onResetPassChange(value: String) {
        if (_uiState.value.resetting) return
        _uiState.update {
            it.copy(
                resetPass = value,
                resetError = null,
                resetTooShort = false,
                resetMismatch = false,
                resetDone = false,
            )
        }
    }

    fun onResetConfirmChange(value: String) {
        if (_uiState.value.resetting) return
        _uiState.update {
            it.copy(resetConfirm = value, resetError = null, resetMismatch = false, resetDone = false)
        }
    }

    fun cancelResetMemberPassword() {
        if (_uiState.value.resetting) return
        _uiState.update {
            it.copy(
                resetId = null,
                resetPass = "",
                resetConfirm = "",
                resetError = null,
                resetTooShort = false,
                resetMismatch = false,
            )
        }
    }

    fun confirmResetMemberPassword() {
        val current = _uiState.value
        val userId = current.resetId ?: return
        if (!current.canManage || current.resetting) return
        if (current.resetPass.length < MIN_PASS_LENGTH) {
            _uiState.update { it.copy(resetTooShort = true) }
            return
        }
        if (current.resetPass != current.resetConfirm) {
            _uiState.update { it.copy(resetMismatch = true) }
            return
        }

        _uiState.update { it.copy(resetting = true, resetError = null, resetDone = false) }
        viewModelScope.launch {
            realmRepository.resetMemberPassword(userId, current.resetPass)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            resetting = false,
                            resetId = null,
                            resetPass = "",
                            resetConfirm = "",
                            resetDone = true,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(resetting = false, resetError = failure as? ApiFailure) }
                }
        }
    }

    fun requestToggleMember(userId: Int) {
        val current = _uiState.value
        if (!current.canManage || current.togglingId != null || current.pendingToggleId != null) return
        val member = current.members.firstOrNull { it.id == userId } ?: return
        if (member.role == RealmRole.OWNER) return
        _uiState.update {
            it.copy(pendingToggleId = userId, activated = false, deactivated = false)
        }
    }

    fun cancelToggleMember() {
        if (_uiState.value.togglingId != null) return
        _uiState.update { it.copy(pendingToggleId = null) }
    }

    fun confirmToggleMember() {
        val current = _uiState.value
        val userId = current.pendingToggleId ?: return
        if (!current.canManage || current.togglingId != null) return
        val member = current.members.firstOrNull { it.id == userId } ?: return
        val deactivating = member.isActive

        _uiState.update { it.copy(pendingToggleId = null, togglingId = userId, error = null) }
        viewModelScope.launch {
            val result = if (deactivating) {
                realmRepository.deactivateMember(userId)
            } else {
                realmRepository.activateMember(userId)
            }
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        togglingId = null,
                        activated = !deactivating,
                        deactivated = deactivating,
                    )
                }
                load()
            }.onFailure { failure ->
                _uiState.update { it.copy(togglingId = null, error = failure as? ApiFailure) }
            }
        }
    }

    fun consumeAdded() {
        _uiState.update { it.copy(added = false) }
    }

    fun consumeRemoved() {
        _uiState.update { it.copy(removed = false) }
    }

    fun consumeUpdated() {
        _uiState.update { it.copy(updated = false) }
    }

    fun consumeResetDone() {
        _uiState.update { it.copy(resetDone = false) }
    }

    fun consumeActivated() {
        _uiState.update { it.copy(activated = false) }
    }

    fun consumeDeactivated() {
        _uiState.update { it.copy(deactivated = false) }
    }

    private fun canManage(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.REALM_MANAGE_MEMBERS)
    }

    private companion object {
        const val EMAIL_KEY = "member_email"
        const val FIRSTNAME_KEY = "member_firstname"
        const val LASTNAME_KEY = "member_lastname"
        const val MIN_PASS_LENGTH = 8
        val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
