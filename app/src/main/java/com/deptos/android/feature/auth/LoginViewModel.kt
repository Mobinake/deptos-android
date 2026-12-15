package com.deptos.android.feature.auth

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val submitting: Boolean = false,
    val error: ApiFailure? = null,
    val missingFields: Boolean = false,
    val signupOpen: Boolean = false,
    val signupCheckFailed: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        LoginUiState(email = savedStateHandle.get<String>(EMAIL_KEY) ?: ""),
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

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

    fun onEmailChange(value: String) {
        savedStateHandle[EMAIL_KEY] = value
        _uiState.update { it.copy(email = value, error = null, missingFields = false) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, error = null, missingFields = false) }
    }

    fun submit() {
        val current = _uiState.value
        if (current.email.isBlank() || current.password.isBlank()) {
            _uiState.update { it.copy(missingFields = true) }
            return
        }
        if (current.submitting) return

        _uiState.update { it.copy(submitting = true, error = null, missingFields = false) }
        viewModelScope.launch {
            val result = auth.login(current.email, current.password)
            _uiState.update { state ->
                if (result.isSuccess) {
                    state.copy(submitting = false, password = "")
                } else {
                    state.copy(submitting = false, error = result.exceptionOrNull() as? ApiFailure)
                }
            }
        }
    }

    private companion object {
        const val EMAIL_KEY = "email"
    }
}
