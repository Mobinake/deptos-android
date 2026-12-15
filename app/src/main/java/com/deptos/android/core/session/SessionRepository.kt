package com.deptos.android.core.session

import com.deptos.android.core.datastore.ServerUrlStorage
import com.deptos.android.core.network.ApiEndpoint
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.ChangePasswordRequestDto
import com.deptos.android.data.remote.dto.LoginRequestDto
import com.deptos.android.data.remote.dto.MeDto
import com.deptos.android.data.remote.dto.RefreshRequestDto
import com.deptos.android.data.remote.dto.SignupRequestDto
import com.deptos.android.data.repository.toAccount
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import retrofit2.HttpException

@Singleton
class SessionRepository @Inject constructor(
    private val api: DeptosApi,
    @param:Named("plain") private val plainApi: DeptosApi,
    private val store: SessionStorage,
    private val tokens: SessionTokens,
    private val endpoint: ApiEndpoint,
    private val serverUrlStore: ServerUrlStorage,
    private val json: Json,
    private val sessionBus: SessionBus,
    private val cleaner: SessionLocalStore,
) : AuthGateway {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    private val bootstrapMutex = Mutex()
    private var bootstrapped = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            sessionBus.revoked.drop(1).collect {
                tokens.clear()
                _state.value = SessionState.LoggedOut
            }
        }
    }

    override suspend fun bootstrap() {
        bootstrapMutex.withLock {
            if (bootstrapped) return@withLock
            try {
                serverUrlStore.read()?.let { endpoint.override(it) }
                val stored = store.read()
                if (stored == null) {
                    _state.value = SessionState.LoggedOut
                    bootstrapped = true
                    return@withLock
                }
                tokens.set(stored.accessToken, stored.refreshToken)

                val cached = runCatching { json.decodeFromString<MeDto>(stored.userJson) }.getOrNull()
                if (cached == null) {
                    clearLocalSession()
                    bootstrapped = true
                    return@withLock
                }
                _state.value = SessionState.LoggedIn(cached.toAccount())
                cleaner.cacheUser(cached.toAccount())

                runCatching { api.me() }
                    .onSuccess { me ->
                        store.write(stored.copy(userJson = json.encodeToString(me)))
                        cleaner.cacheUser(me.toAccount())
                        _state.value = SessionState.LoggedIn(me.toAccount())
                    }
                    .onFailure { failure ->
                        if (failure.toApiFailure() is ApiFailure.Unauthorized) {
                            cleaner.clearLocalData()
                            clearLocalSession()
                        }
                    }
                bootstrapped = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // why: si falla la lectura del storage, el próximo bootstrap debe reintentar — #2
            }
        }
    }

    override suspend fun login(email: String, password: String): Result<Unit> {
        val previousStored = runCatching { store.read() }.getOrNull()
        val previousState = _state.value
        return try {
            val response = plainApi.login(LoginRequestDto(email.trim(), password))
            tokens.set(response.accessToken, response.refreshToken)
            val me = api.me()
            val previousId = previousStored?.let { stored ->
                runCatching { json.decodeFromString<MeDto>(stored.userJson).id }.getOrNull()
            }
            store.write(
                StoredSession(
                    accessToken = response.accessToken,
                    refreshToken = response.refreshToken,
                    userJson = json.encodeToString(me),
                ),
            )
            // why: si entra otra cuenta, los datos de la organización anterior no pueden quedar
            // cacheados en Room — #6
            if (previousId != null && previousId != me.id) cleaner.clearLocalData()
            cleaner.cacheUser(me.toAccount())
            _state.value = SessionState.LoggedIn(me.toAccount())
            Result.success(Unit)
        } catch (error: HttpException) {
            rollbackSession(previousStored, previousState)
            Result.failure(if (error.code() == 401) ApiFailure.InvalidCredentials() else error.toApiFailure())
        } catch (error: Throwable) {
            rollbackSession(previousStored, previousState)
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun signup(request: SignupRequest): Result<Unit> {
        val previousStored = runCatching { store.read() }.getOrNull()
        val previousState = _state.value
        return try {
            val response = plainApi.signup(
                SignupRequestDto(
                    email = request.email.trim(),
                    password = request.password,
                    firstname = request.firstname.trim(),
                    lastname = request.lastname.trim(),
                    name = request.realmName.trim().ifBlank { null },
                ),
            )
            tokens.set(response.accessToken, response.refreshToken)
            val me = api.me()
            store.write(
                StoredSession(
                    accessToken = response.accessToken,
                    refreshToken = response.refreshToken,
                    userJson = json.encodeToString(me),
                ),
            )
            cleaner.clearLocalData()
            cleaner.cacheUser(me.toAccount())
            _state.value = SessionState.LoggedIn(me.toAccount())
            Result.success(Unit)
        } catch (error: Throwable) {
            rollbackSession(previousStored, previousState)
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun signupOpen(): Result<Boolean> = try {
        Result.success(plainApi.signupStatus().open)
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    override suspend fun logout() {
        val refresh = tokens.refreshToken
        if (!refresh.isNullOrBlank()) {
            runCatching { api.logout(RefreshRequestDto(refresh)) }
        }
        try {
            cleaner.clearLocalData()
        } finally {
            clearLocalSession()
        }
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> = try {
        api.changePassword(ChangePasswordRequestDto(currentPassword, newPassword))
        // why: el servidor invalida las sesiones previas al cambiar la clave; seguir con el token
        // viejo sólo produce 401 en la pantalla siguiente — #6
        clearLocalSession()
        Result.success(Unit)
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    override suspend fun refreshProfile(): Result<Unit> = try {
        val startedState = _state.value as? SessionState.LoggedIn
        val startedSession = store.read()
        val me = api.me()
        val current = _state.value
        val latest = store.read()
        val stillCurrent = startedState != null &&
            current is SessionState.LoggedIn &&
            current.user.id == startedState.user.id &&
            startedSession != null &&
            latest != null &&
            latest.accessToken == startedSession.accessToken
        if (stillCurrent) {
            store.write(latest.copy(userJson = json.encodeToString(me)))
            _state.value = SessionState.LoggedIn(me.toAccount())
        }
        Result.success(Unit)
    } catch (error: Throwable) {
        val failure = error.toApiFailure()
        if (failure is ApiFailure.Unauthorized) {
            cleaner.clearLocalData()
            clearLocalSession()
        }
        Result.failure(failure)
    }

    override suspend fun overrideServerUrl(url: String): Boolean {
        if (!endpoint.override(url)) return false
        serverUrlStore.write(url.trim())
        return true
    }

    private suspend fun rollbackSession(previousStored: StoredSession?, previousState: SessionState) {
        if (previousStored != null) {
            tokens.set(previousStored.accessToken, previousStored.refreshToken)
            runCatching { store.write(previousStored) }
            val previousUser = (previousState as? SessionState.LoggedIn)?.user
                ?: runCatching { json.decodeFromString<MeDto>(previousStored.userJson).toAccount() }.getOrNull()
            _state.value = previousUser
                ?.let { SessionState.LoggedIn(it) }
                ?: SessionState.LoggedOut
            if (previousUser != null) runCatching { cleaner.cacheUser(previousUser) }
        } else {
            tokens.clear()
            runCatching { store.clearStored() }
            _state.value = SessionState.LoggedOut
        }
    }

    private suspend fun clearLocalSession() {
        tokens.clear()
        store.clearStored()
        _state.value = SessionState.LoggedOut
    }
}
