package com.deptos.android.core.session

import com.deptos.android.domain.model.UserAccount
import kotlinx.coroutines.flow.StateFlow

sealed interface SessionState {
    data object Loading : SessionState

    data object LoggedOut : SessionState

    data class LoggedIn(val user: UserAccount) : SessionState
}

interface AuthGateway {
    val state: StateFlow<SessionState>

    suspend fun bootstrap()

    suspend fun login(email: String, password: String): Result<Unit>

    suspend fun signup(request: SignupRequest): Result<Unit>

    suspend fun signupOpen(): Result<Boolean>

    suspend fun logout()

    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit>

    suspend fun refreshProfile(): Result<Unit>

    suspend fun overrideServerUrl(url: String): Boolean
}

data class SignupRequest(
    val email: String,
    val password: String,
    val firstname: String,
    val lastname: String,
    val realmName: String,
)

interface SessionLocalStore {
    suspend fun cacheUser(user: UserAccount)

    suspend fun clearLocalData()
}
