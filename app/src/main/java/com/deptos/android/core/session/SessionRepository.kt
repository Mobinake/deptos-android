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
    private val sessionMutex = Mutex()
    private var sessionGeneration = 0L
    private var bootstrapped = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            sessionBus.revoked.drop(1).collect {
                sessionMutex.withLock {
                    sessionGeneration += 1
                    tokens.clear()
                    _state.value = SessionState.LoggedOut
                }
            }
        }
    }

    override suspend fun bootstrap() {
        bootstrapMutex.withLock {
            if (bootstrapped) return@withLock
            try {
                serverUrlStore.read()?.let { endpoint.override(it) }
                val generation = sessionMutex.withLock { sessionGeneration }
                val stored = store.read()
                if (stored == null) {
                    sessionMutex.withLock {
                        if (sessionGeneration == generation) {
                            _state.value = SessionState.LoggedOut
                        }
                    }
                    bootstrapped = true
                    return@withLock
                }

                val cached = runCatching { json.decodeFromString<MeDto>(stored.userJson) }.getOrNull()
                if (cached == null) {
                    sessionMutex.withLock {
                        if (sessionGeneration == generation) {
                            invalidateSessionLocked()
                        }
                    }
                    bootstrapped = true
                    return@withLock
                }

                val installed = sessionMutex.withLock {
                    if (sessionGeneration != generation) {
                        false
                    } else {
                        tokens.set(stored.accessToken, stored.refreshToken)
                        _state.value = SessionState.LoggedIn(cached.toAccount())
                        cleaner.cacheUser(cached.toAccount())
                        true
                    }
                }
                if (installed) {
                    runCatching { api.me() }
                        .onSuccess { me ->
                            sessionMutex.withLock {
                                if (sessionGeneration == generation) {
                                    store.write(stored.copy(userJson = json.encodeToString(me)))
                                    cleaner.cacheUser(me.toAccount())
                                    _state.value = SessionState.LoggedIn(me.toAccount())
                                }
                            }
                        }
                        .onFailure { failure ->
                            if (failure.toApiFailure() is ApiFailure.Unauthorized) {
                                sessionMutex.withLock {
                                    if (sessionGeneration == generation) {
                                        invalidateWithCleanerLocked()
                                    }
                                }
                            }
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
        val snapshot = snapshotSession()
        return try {
            val response = plainApi.login(LoginRequestDto(email.trim(), password))
            val tokensSet = sessionMutex.withLock {
                if (sessionGeneration != snapshot.generation) {
                    false
                } else {
                    tokens.set(response.accessToken, response.refreshToken)
                    true
                }
            }
            if (!tokensSet) return Result.failure(ApiFailure.Unauthorized())
            val me = api.me()
            val published = sessionMutex.withLock {
                if (sessionGeneration != snapshot.generation) {
                    false
                } else {
                    val previousId = snapshot.stored?.let { stored ->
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
                    sessionGeneration += 1
                    true
                }
            }
            if (published) {
                Result.success(Unit)
            } else {
                Result.failure(ApiFailure.Unauthorized())
            }
        } catch (error: HttpException) {
            rollbackSession(snapshot)
            Result.failure(if (error.code() == 401) ApiFailure.InvalidCredentials() else error.toApiFailure())
        } catch (error: Throwable) {
            rollbackSession(snapshot)
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun signup(request: SignupRequest): Result<Unit> {
        val snapshot = snapshotSession()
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
            val tokensSet = sessionMutex.withLock {
                if (sessionGeneration != snapshot.generation) {
                    false
                } else {
                    tokens.set(response.accessToken, response.refreshToken)
                    true
                }
            }
            if (!tokensSet) return Result.failure(ApiFailure.Unauthorized())
            val me = api.me()
            val published = sessionMutex.withLock {
                if (sessionGeneration != snapshot.generation) {
                    false
                } else {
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
                    sessionGeneration += 1
                    true
                }
            }
            if (published) {
                Result.success(Unit)
            } else {
                Result.failure(ApiFailure.Unauthorized())
            }
        } catch (error: Throwable) {
            rollbackSession(snapshot)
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
        val generation = sessionMutex.withLock {
            sessionGeneration += 1
            sessionGeneration
        }
        if (!refresh.isNullOrBlank()) {
            runCatching { api.logout(RefreshRequestDto(refresh)) }
        }
        sessionMutex.withLock {
            if (sessionGeneration == generation) {
                try {
                    cleaner.clearLocalData()
                } finally {
                    clearLocalSessionLocked()
                }
            }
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

    override suspend fun refreshProfile(): Result<Unit> {
        val snapshot = snapshotSession()
        return try {
            val me = api.me()
            sessionMutex.withLock {
                if (sessionGeneration == snapshot.generation) {
                    val startedState = snapshot.state as? SessionState.LoggedIn
                    val startedSession = snapshot.stored
                    val current = _state.value
                    val latest = runCatching { store.read() }.getOrNull()
                    val stillCurrent = startedState != null &&
                        current is SessionState.LoggedIn &&
                        current.user.id == startedState.user.id &&
                        startedSession != null &&
                        latest != null &&
                        latest.accessToken == startedSession.accessToken
                    if (stillCurrent) {
                        store.write(latest!!.copy(userJson = json.encodeToString(me)))
                        _state.value = SessionState.LoggedIn(me.toAccount())
                    }
                }
            }
            Result.success(Unit)
        } catch (error: Throwable) {
            val failure = error.toApiFailure()
            if (failure is ApiFailure.Unauthorized) {
                sessionMutex.withLock {
                    if (sessionGeneration == snapshot.generation) {
                        invalidateWithCleanerLocked()
                    }
                }
            }
            Result.failure(failure)
        }
    }

    override suspend fun overrideServerUrl(url: String): Boolean {
        if (!endpoint.override(url)) return false
        serverUrlStore.write(url.trim())
        return true
    }

    private suspend fun snapshotSession(): SessionSnapshot = sessionMutex.withLock {
        SessionSnapshot(
            generation = sessionGeneration,
            stored = runCatching { store.read() }.getOrNull(),
            state = _state.value,
        )
    }

    private suspend fun rollbackSession(snapshot: SessionSnapshot) {
        sessionMutex.withLock {
            if (sessionGeneration != snapshot.generation) return@withLock
            val previousStored = snapshot.stored
            val previousState = snapshot.state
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
    }

    private suspend fun invalidateWithCleanerLocked() {
        sessionGeneration += 1
        try {
            cleaner.clearLocalData()
        } finally {
            clearLocalSessionLocked()
        }
    }

    private suspend fun invalidateSessionLocked() {
        sessionGeneration += 1
        clearLocalSessionLocked()
    }

    private suspend fun clearLocalSessionLocked() {
        try {
            tokens.clear()
            store.clearStored()
        } finally {
            _state.value = SessionState.LoggedOut
        }
    }

    private suspend fun clearLocalSession() {
        sessionMutex.withLock { invalidateSessionLocked() }
    }

    private data class SessionSnapshot(
        val generation: Long,
        val stored: StoredSession?,
        val state: SessionState,
    )
}
