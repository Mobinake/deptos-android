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
    private var bootstrapDone = false
    private var activeSessionId: Long? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            sessionBus.revoked.drop(1).collect { revocation ->
                tokens.mutex.withLock {
                    if (activeSessionId == null || activeSessionId == revocation.sessionId) {
                        activeSessionId = null
                        tokens.clear()
                        _state.value = SessionState.LoggedOut
                    }
                }
            }
        }
    }

    override suspend fun bootstrap() {
        bootstrapMutex.withLock {
            if (bootstrapDone) return@withLock
            try {
                serverUrlStore.read()?.let { endpoint.override(it) }
                if (recoverPendingSignOut()) return@withLock
                if (recoverPendingLocalCleanup()) return@withLock

                val snapshotSessionId = tokens.mutex.withLock { tokens.sessionId }
                val stored = store.read()
                if (stored == null) {
                    tokens.mutex.withLock {
                        if (tokens.sessionId == snapshotSessionId) {
                            _state.value = SessionState.LoggedOut
                        }
                        bootstrapDone = true
                    }
                    return@withLock
                }

                val cached = runCatching { json.decodeFromString<MeDto>(stored.userJson) }.getOrNull()
                if (cached == null) {
                    tokens.mutex.withLock {
                        if (tokens.sessionId == snapshotSessionId) {
                            signOutLocked(clearLocalData = false)
                        }
                        bootstrapDone = true
                    }
                    return@withLock
                }

                val installedSessionId = tokens.mutex.withLock {
                    if (tokens.sessionId != snapshotSessionId) {
                        null
                    } else {
                        val sessionId = tokens.beginSession(stored.accessToken, stored.refreshToken)
                        activeSessionId = sessionId
                        _state.value = SessionState.LoggedIn(cached.toAccount())
                        cleaner.cacheUser(cached.toAccount())
                        sessionId
                    }
                }
                if (installedSessionId != null) {
                    try {
                        val me = api.me()
                        tokens.mutex.withLock {
                            if (tokens.sessionId == installedSessionId) {
                                store.write(stored.copy(userJson = json.encodeToString(me)))
                                cleaner.cacheUser(me.toAccount())
                                _state.value = SessionState.LoggedIn(me.toAccount())
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        if (failure.toApiFailure() is ApiFailure.Unauthorized) {
                            tokens.mutex.withLock {
                                if (tokens.sessionId == installedSessionId) {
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
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    override suspend fun logout() {
        val (credentials, logoutSessionId, signedOutSessionId) = tokens.mutex.withLock {
            val signedOut = tokens.sessionId
            val current = tokens.snapshot
            val logoutScope = tokens.advanceSession()
            Triple(current, logoutScope, signedOut)
        }
        val refresh = credentials.refreshToken
        val access = credentials.accessToken
        if (!refresh.isNullOrBlank() && !access.isNullOrBlank()) {
            revokeRefreshToken(access, refresh)
        }
        tokens.mutex.withLock {
            if (tokens.sessionId == logoutSessionId) {
                finishSignOutLocked(signedOutSessionId, clearLocalData = true)
            }
        }
    }

    private suspend fun revokeRefreshToken(access: String, refresh: String) {
        val firstAttempt = runCatching {
            plainApi.logoutWithToken("Bearer $access", RefreshRequestDto(refresh))
        }
        if (firstAttempt.isSuccess) return
        if ((firstAttempt.exceptionOrNull() as? HttpException)?.code() != 401) return
        val renewed = runCatching { plainApi.refresh(RefreshRequestDto(refresh)) }.getOrNull() ?: return
        runCatching {
            plainApi.logoutWithToken("Bearer ${renewed.accessToken}", RefreshRequestDto(renewed.refreshToken))
        }
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        val initiatingSessionId = tokens.mutex.withLock { tokens.sessionId }
        return try {
            api.changePassword(ChangePasswordRequestDto(currentPassword, newPassword))
            // why: el servidor invalida las sesiones previas al cambiar la clave; seguir con el token
            // viejo sólo produce 401 en la pantalla siguiente — #6
            tokens.mutex.withLock {
                if (tokens.sessionId == initiatingSessionId) {
                    signOutLocked(clearLocalData = false)
                }
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error.toApiFailure())
        }
    }

    override suspend fun refreshProfile(): Result<Unit> {
        val snapshot = snapshotSession().getOrElse { return Result.failure(it.toApiFailure()) }
        return try {
            val me = api.me()
            tokens.mutex.withLock {
                if (tokens.sessionId == snapshot.sessionId) {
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val failure = error.toApiFailure()
            if (failure is ApiFailure.Unauthorized) {
                tokens.mutex.withLock {
                    if (tokens.sessionId == snapshot.sessionId) {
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

    private suspend fun recoverPendingSignOut(): Boolean = tokens.mutex.withLock {
        val pendingId = store.pendingSignOutSessionId() ?: return@withLock false
        if (activeSessionId != null && activeSessionId != pendingId) {
            runCatching { store.clearSignOutPending() }
            bootstrapDone = true
            return@withLock true
        }
        val cleared = runCatching { store.clearStored() }
        tokens.advanceSession()
        tokens.clear()
        activeSessionId = null
        _state.value = SessionState.LoggedOut
        if (cleared.isSuccess) {
            bootstrapDone = true
        }
        true
    }

    private suspend fun recoverPendingLocalCleanup(): Boolean {
        val failure = tokens.mutex.withLock {
            val cleanupFailure = runPendingLocalCleanup(store, cleaner)
            if (cleanupFailure != null && activeSessionId == null) {
                _state.value = SessionState.LoggedOut
            }
            cleanupFailure
        }
        return failure != null
    }

    private suspend fun snapshotSession(): Result<SessionSnapshot> = tokens.mutex.withLock {
        try {
            Result.success(
                SessionSnapshot(
                    sessionId = tokens.sessionId,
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
    ): Result<Unit> = tokens.mutex.withLock {
        if (tokens.sessionId != snapshot.sessionId) {
            return@withLock Result.failure(ApiFailure.Unauthorized())
        }
        runPendingLocalCleanup(store, cleaner)?.let { failure ->
            return@withLock Result.failure(failure.toApiFailure())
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
        val sessionId = tokens.beginSession(accessToken, refreshToken)
        activeSessionId = sessionId
        _state.value = SessionState.LoggedIn(account)
        Result.success(Unit)
    }

    private suspend fun settleEmptySessionOnFailure(snapshot: SessionSnapshot) {
        tokens.mutex.withLock {
            if (tokens.sessionId == snapshot.sessionId && snapshot.stored == null) {
                tokens.clear()
                _state.value = SessionState.LoggedOut
            }
        }
    }

    private suspend fun signOutLocked(clearLocalData: Boolean) {
        val signedOutSessionId = tokens.sessionId
        tokens.advanceSession()
        finishSignOutLocked(signedOutSessionId, clearLocalData)
    }

    private suspend fun finishSignOutLocked(signedOutSessionId: Long, clearLocalData: Boolean) {
        activeSessionId = null
        _state.value = SessionState.LoggedOut
        val failures = signOutCleanup(
            tokens = tokens,
            store = store,
            cleaner = cleaner,
            signedOutSessionId = signedOutSessionId,
            clearLocalData = clearLocalData,
        )
        if (failures.isNotEmpty()) {
            val primary = failures.first()
            failures.drop(1).forEach(primary::addSuppressed)
            throw primary
        }
    }

    private data class SessionSnapshot(
        val sessionId: Long,
        val stored: StoredSession?,
        val state: SessionState,
    )
}
