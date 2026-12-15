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

    private val stateMutex = Mutex()
    private val bootstrapMutex = Mutex()
    private var generation = 0L
    private var bootstrapDone = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            sessionBus.revoked.drop(1).collect {
                stateMutex.withLock {
                    generation += 1
                    tokens.clear()
                    _state.value = SessionState.LoggedOut
                }
            }
        }
    }

    override suspend fun bootstrap() {
        bootstrapMutex.withLock {
            if (bootstrapDone) return@withLock
            try {
                serverUrlStore.read()?.let { endpoint.override(it) }
                if (retryPendingSignOutLocked()) return@withLock

                val currentGeneration = stateMutex.withLock { generation }
                val stored = store.read()
                if (stored == null) {
                    stateMutex.withLock {
                        if (generation == currentGeneration) {
                            _state.value = SessionState.LoggedOut
                        }
                        bootstrapDone = true
                    }
                    return@withLock
                }

                val cached = runCatching { json.decodeFromString<MeDto>(stored.userJson) }.getOrNull()
                if (cached == null) {
                    stateMutex.withLock {
                        if (generation == currentGeneration) {
                            signOutLocked(clearLocalData = false)
                        }
                        bootstrapDone = true
                    }
                    return@withLock
                }

                val installed = stateMutex.withLock {
                    if (generation != currentGeneration) {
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
                            stateMutex.withLock {
                                if (generation == currentGeneration) {
                                    store.write(stored.copy(userJson = json.encodeToString(me)))
                                    cleaner.cacheUser(me.toAccount())
                                    _state.value = SessionState.LoggedIn(me.toAccount())
                                }
                            }
                        }
                        .onFailure { failure ->
                            if (failure.toApiFailure() is ApiFailure.Unauthorized) {
                                stateMutex.withLock {
                                    if (generation == currentGeneration) {
                                        signOutLocked(clearLocalData = true)
                                    }
                                }
                            }
                        }
                }
                bootstrapDone = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // why: si falla la lectura del storage, el próximo bootstrap debe reintentar — #2
            }
        }
    }

    override suspend fun login(email: String, password: String): Result<Unit> {
        val snapshot = snapshotSession().getOrElse { return Result.failure(it.toApiFailure()) }
        return try {
            val response = plainApi.login(LoginRequestDto(email.trim(), password))
            val me = plainApi.meWithToken("Bearer ${response.accessToken}")
            commitNewSession(
                snapshot = snapshot,
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                me = me,
                clearLocalData = false,
            )
        } catch (error: HttpException) {
            settleEmptySessionOnFailure(snapshot)
            Result.failure(if (error.code() == 401) ApiFailure.InvalidCredentials() else error.toApiFailure())
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            settleEmptySessionOnFailure(snapshot)
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun signup(request: SignupRequest): Result<Unit> {
        val snapshot = snapshotSession().getOrElse { return Result.failure(it.toApiFailure()) }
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
            val me = plainApi.meWithToken("Bearer ${response.accessToken}")
            commitNewSession(
                snapshot = snapshot,
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                me = me,
                clearLocalData = true,
            )
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            settleEmptySessionOnFailure(snapshot)
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun signupOpen(): Result<Boolean> = try {
        Result.success(plainApi.signupStatus().open)
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    override suspend fun logout() {
        val (refresh, logoutGeneration) = stateMutex.withLock {
            generation += 1
            tokens.refreshToken to generation
        }
        if (!refresh.isNullOrBlank()) {
            runCatching { api.logout(RefreshRequestDto(refresh)) }
        }
        stateMutex.withLock {
            if (generation == logoutGeneration) {
                signOutLocked(clearLocalData = true)
            }
        }
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        val initiatingGeneration = stateMutex.withLock { generation }
        return try {
            api.changePassword(ChangePasswordRequestDto(currentPassword, newPassword))
            // why: el servidor invalida las sesiones previas al cambiar la clave; seguir con el token
            // viejo sólo produce 401 en la pantalla siguiente — #6
            stateMutex.withLock {
                if (generation == initiatingGeneration) {
                    signOutLocked(clearLocalData = false)
                }
            }
            Result.success(Unit)
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun refreshProfile(): Result<Unit> {
        val snapshot = snapshotSession().getOrElse { return Result.failure(it.toApiFailure()) }
        return try {
            val me = api.me()
            stateMutex.withLock {
                if (generation == snapshot.generation) {
                    val startedState = snapshot.state as? SessionState.LoggedIn
                    val startedSession = snapshot.stored
                    val current = _state.value
                    val latest = store.read()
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
            if (error is CancellationException) throw error
            val failure = error.toApiFailure()
            if (failure is ApiFailure.Unauthorized) {
                stateMutex.withLock {
                    if (generation == snapshot.generation) {
                        signOutLocked(clearLocalData = true)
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

    private suspend fun retryPendingSignOutLocked(): Boolean {
        if (!store.isSignOutPending()) return false
        val cleared = runCatching { store.clearStored() }
        stateMutex.withLock {
            generation += 1
            tokens.clear()
            _state.value = SessionState.LoggedOut
            if (cleared.isSuccess) bootstrapDone = true
        }
        return true
    }

    private suspend fun snapshotSession(): Result<SessionSnapshot> = stateMutex.withLock {
        try {
            Result.success(
                SessionSnapshot(
                    generation = generation,
                    stored = store.read(),
                    state = _state.value,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private suspend fun commitNewSession(
        snapshot: SessionSnapshot,
        accessToken: String,
        refreshToken: String,
        me: MeDto,
        clearLocalData: Boolean,
    ): Result<Unit> = stateMutex.withLock {
        if (generation != snapshot.generation) {
            return@withLock Result.failure(ApiFailure.Unauthorized())
        }
        val previousId = snapshot.stored?.let { stored ->
            runCatching { json.decodeFromString<MeDto>(stored.userJson).id }.getOrNull()
        }
        // why: si entra otra cuenta, los datos de la organización anterior no pueden quedar
        // cacheados en Room — #6
        if (clearLocalData || (previousId != null && previousId != me.id)) {
            cleaner.clearLocalData()
        }
        val account = me.toAccount()
        cleaner.cacheUser(account)
        store.write(
            StoredSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                userJson = json.encodeToString(me),
            ),
        )
        tokens.set(accessToken, refreshToken)
        _state.value = SessionState.LoggedIn(account)
        generation += 1
        Result.success(Unit)
    }

    private suspend fun settleEmptySessionOnFailure(snapshot: SessionSnapshot) {
        stateMutex.withLock {
            if (generation == snapshot.generation && snapshot.stored == null) {
                tokens.clear()
                _state.value = SessionState.LoggedOut
            }
        }
    }

    private suspend fun signOutLocked(clearLocalData: Boolean) {
        generation += 1
        tokens.clear()
        _state.value = SessionState.LoggedOut
        val failures = mutableListOf<Throwable>()
        try {
            store.markSignOutPending()
        } catch (error: Throwable) {
            failures += error
        }
        if (clearLocalData) {
            try {
                cleaner.clearLocalData()
            } catch (error: Throwable) {
                failures += error
            }
        }
        try {
            store.clearStored()
        } catch (error: Throwable) {
            failures += error
        }
        if (failures.isNotEmpty()) {
            val primary = failures.first()
            failures.drop(1).forEach(primary::addSuppressed)
            throw primary
        }
    }

    private data class SessionSnapshot(
        val generation: Long,
        val stored: StoredSession?,
        val state: SessionState,
    )
}
