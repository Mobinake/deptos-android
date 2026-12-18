package com.deptos.android.feature.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.BuildConfig
import com.deptos.android.core.datastore.ServerUrlStorage
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LanguageStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.repository.DashboardRepository
import com.deptos.android.domain.repository.EmailRepository
import com.deptos.android.domain.repository.RealmRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val user: UserAccount? = null,
    val organization: Organization? = null,
    val organizationError: ApiFailure? = null,
    val canManageRealm: Boolean = false,
    val canManageMembers: Boolean = false,
    val canViewDocuments: Boolean = false,
    val smtpToEmail: String = "",
    val smtpTesting: Boolean = false,
    val smtpSent: Boolean = false,
    val smtpError: ApiFailure? = null,
    val currentPassword: String = "",
    val newPassword: String = "",
    val repeatPassword: String = "",
    val changingPassword: Boolean = false,
    val passwordError: ApiFailure? = null,
    val passwordMissingFields: Boolean = false,
    val passwordMismatch: Boolean = false,
    val passwordChanged: Boolean = false,
    val serverUrl: String = "",
    val serverUrlEditable: Boolean = BuildConfig.DEBUG,
    val serverUrlError: String? = null,
    val serverUrlSaved: Boolean = false,
    val pendingOps: Int = 0,
    val logoutConfirmVisible: Boolean = false,
    val language: AppLanguage = AppLanguage.default,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val auth: AuthGateway,
    private val realmRepository: RealmRepository,
    private val emailRepository: EmailRepository,
    private val serverUrlStore: ServerUrlStorage,
    private val savedStateHandle: SavedStateHandle,
    private val dashboardRepository: DashboardRepository,
    private val languageStore: LanguageStorage,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        SettingsUiState(
            user = currentUser(),
            canManageRealm = currentUser()?.hasPermission(Permissions.REALM_MANAGE) == true,
            canManageMembers = currentUser()?.hasPermission(Permissions.REALM_MANAGE_MEMBERS) == true,
            canViewDocuments = currentUser()?.hasPermission(Permissions.DOCUMENT_VIEW) == true,
            serverUrl = savedStateHandle.get<String>(SERVER_URL_KEY) ?: BuildConfig.DEPTOS_BASE_URL,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            serverUrlStore.read()?.let { stored ->
                if (savedStateHandle.get<String>(SERVER_URL_KEY) == null) {
                    _uiState.update { it.copy(serverUrl = stored) }
                }
            }
        }
        viewModelScope.launch {
            realmRepository.observe().collect { organization ->
                _uiState.update { it.copy(organization = organization) }
            }
        }
        viewModelScope.launch {
            dashboardRepository.observePendingOps().collect { count ->
                _uiState.update { it.copy(pendingOps = count) }
            }
        }
        viewModelScope.launch {
            languageStore.language.collect { language ->
                _uiState.update { it.copy(language = language) }
            }
        }
        refreshOrganization()
    }

    fun refreshOrganization() {
        viewModelScope.launch {
            realmRepository.refresh()
                .onFailure { failure ->
                    _uiState.update { it.copy(organizationError = failure as? ApiFailure) }
                }
                .onSuccess { _uiState.update { it.copy(organizationError = null) } }
        }
    }

    fun onCurrentPasswordChange(value: String) {
        _uiState.update {
            it.copy(currentPassword = value, passwordError = null, passwordMissingFields = false, passwordChanged = false)
        }
    }

    fun onNewPasswordChange(value: String) {
        _uiState.update {
            it.copy(newPassword = value, passwordError = null, passwordMissingFields = false, passwordMismatch = false)
        }
    }

    fun onRepeatPasswordChange(value: String) {
        _uiState.update { it.copy(repeatPassword = value, passwordMismatch = false) }
    }

    fun changePassword() {
        val current = _uiState.value
        if (current.changingPassword) return
        if (current.currentPassword.isBlank() || current.newPassword.isBlank()) {
            _uiState.update { it.copy(passwordMissingFields = true) }
            return
        }
        if (current.newPassword != current.repeatPassword) {
            _uiState.update { it.copy(passwordMismatch = true) }
            return
        }

        _uiState.update { it.copy(changingPassword = true, passwordError = null) }
        viewModelScope.launch {
            val result = auth.changePassword(current.currentPassword, current.newPassword)
            _uiState.update { state ->
                if (result.isSuccess) {
                    state.copy(
                        changingPassword = false,
                        currentPassword = "",
                        newPassword = "",
                        repeatPassword = "",
                        passwordChanged = true,
                        passwordError = null,
                    )
                } else {
                    state.copy(changingPassword = false, passwordError = result.exceptionOrNull() as? ApiFailure)
                }
            }
        }
    }

    fun onServerUrlChange(value: String) {
        savedStateHandle[SERVER_URL_KEY] = value
        _uiState.update { it.copy(serverUrl = value, serverUrlError = null, serverUrlSaved = false) }
    }

    fun saveServerUrl() {
        if (!BuildConfig.DEBUG) return
        val url = _uiState.value.serverUrl.trim()
        if (url.isBlank()) {
            _uiState.update { it.copy(serverUrlError = SERVER_URL_BLANK) }
            return
        }
        viewModelScope.launch {
            val applied = auth.overrideServerUrl(url)
            _uiState.update {
                it.copy(
                    serverUrl = if (applied) url else it.serverUrl,
                    serverUrlError = if (applied) null else SERVER_URL_INVALID,
                    serverUrlSaved = applied,
                )
            }
        }
    }

    fun onSmtpToEmailChange(value: String) {
        _uiState.update { it.copy(smtpToEmail = value, smtpError = null, smtpSent = false) }
    }

    fun testSmtp() {
        val current = _uiState.value
        if (!current.canManageRealm || current.smtpTesting) return
        _uiState.update { it.copy(smtpTesting = true, smtpError = null, smtpSent = false) }
        viewModelScope.launch {
            emailRepository.testSmtp(current.smtpToEmail.trim().ifEmpty { null })
                .onSuccess { _uiState.update { it.copy(smtpTesting = false, smtpSent = true) } }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(smtpTesting = false, smtpSent = false, smtpError = failure as? ApiFailure)
                    }
                }
        }
    }

    fun requestLogout() {
        _uiState.update { it.copy(logoutConfirmVisible = true) }
    }

    fun cancelLogout() {
        _uiState.update { it.copy(logoutConfirmVisible = false) }
    }

    fun confirmLogout() {
        _uiState.update { it.copy(logoutConfirmVisible = false) }
        logout()
    }

    fun logout() {
        viewModelScope.launch { auth.logout() }
    }

    fun selectLanguage(language: AppLanguage) {
        if (_uiState.value.language == language) return
        _uiState.update { it.copy(language = language) }
        viewModelScope.launch { languageStore.write(language) }
    }

    private fun currentUser(): UserAccount? = (auth.state.value as? SessionState.LoggedIn)?.user

    companion object {
        const val SERVER_URL_BLANK = "blank"
        const val SERVER_URL_INVALID = "invalid"
        private const val SERVER_URL_KEY = "server_url"
    }
}
