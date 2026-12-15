package com.deptos.android.feature.auth

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SignupRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SignupUiState(
    val firstname: String = "",
    val lastname: String = "",
    val email: String = "",
    val realmName: String = "",
    val password: String = "",
    val submitting: Boolean = false,
    val error: ApiFailure? = null,
    val missingFields: Boolean = false,
    val signupOpen: Boolean = false,
    val signupCheckFailed: Boolean = false,
)

@HiltViewModel
class SignupViewModel @Inject constructor(
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        SignupUiState(
            firstname = savedStateHandle.get<String>(FIRSTNAME_KEY) ?: "",
            lastname = savedStateHandle.get<String>(LASTNAME_KEY) ?: "",
            email = savedStateHandle.get<String>(EMAIL_KEY) ?: "",
            realmName = savedStateHandle.get<String>(REALM_KEY) ?: "",
        ),
    )
    val uiState: StateFlow<SignupUiState> = _uiState.asStateFlow()

    init {
        checkSignupOpen()
    }

    fun retrySignupOpen() {
        checkSignupOpen()
    }

    private fun checkSignupOpen() {
        _uiState.update { it.copy(signupCheckFailed = false) }
        viewModelScope.launch {
            auth.signupOpen()
                .onSuccess { open ->
                    _uiState.update { it.copy(signupOpen = open, signupCheckFailed = false) }
                }
                .onFailure {
                    _uiState.update { it.copy(signupOpen = false, signupCheckFailed = true) }
                }
        }
    }

    fun onFirstnameChange(value: String) {
        savedStateHandle[FIRSTNAME_KEY] = value
        _uiState.update { it.copy(firstname = value, error = null, missingFields = false) }
    }

    fun onLastnameChange(value: String) {
        savedStateHandle[LASTNAME_KEY] = value
        _uiState.update { it.copy(lastname = value, error = null, missingFields = false) }
    }

    fun onEmailChange(value: String) {
        savedStateHandle[EMAIL_KEY] = value
        _uiState.update { it.copy(email = value, error = null, missingFields = false) }
    }

    fun onRealmNameChange(value: String) {
        savedStateHandle[REALM_KEY] = value
        _uiState.update { it.copy(realmName = value, error = null, missingFields = false) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, error = null, missingFields = false) }
    }

    fun submit() {
        val current = _uiState.value
        val values = listOf(current.firstname, current.lastname, current.email, current.realmName, current.password)
        if (values.any { it.isBlank() }) {
            _uiState.update { it.copy(missingFields = true) }
            return
        }
        if (current.submitting) return

        _uiState.update { it.copy(submitting = true, error = null, missingFields = false) }
        viewModelScope.launch {
            val result = auth.signup(
                SignupRequest(
                    email = current.email,
                    password = current.password,
                    firstname = current.firstname,
                    lastname = current.lastname,
                    realmName = current.realmName,
                ),
            )
            val failure = result.exceptionOrNull() as? ApiFailure
            _uiState.update { state ->
                state.copy(
                    submitting = false,
                    password = if (result.isSuccess) "" else state.password,
                    error = failure,
                    signupOpen = if (failure is ApiFailure.Forbidden) false else state.signupOpen,
                    signupCheckFailed = false,
                )
            }
        }
    }

    private companion object {
        const val FIRSTNAME_KEY = "firstname"
        const val LASTNAME_KEY = "lastname"
        const val EMAIL_KEY = "email"
        const val REALM_KEY = "realm"
    }
}
