package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.signOutCleanup
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

enum class RefreshOutcome {
    /** Hay tokens nuevos: la petición original se puede reintentar. */
    REFRESHED,

    /** El servidor rechazó el refresh token: la sesión ya no sirve. */
    REJECTED,

    /** No se pudo concluir (red caída, timeout, 5xx): no se revoca la sesión. */
    INCONCLUSIVE,
}

interface TokenRefresher {
    fun refreshSync(refreshToken: String): RefreshOutcome

    fun refreshSync(refreshToken: String, sessionId: Long): RefreshOutcome = refreshSync(refreshToken)
}

@Singleton
class TokenAuthenticator @Inject constructor(
    private val tokens: SessionTokens,
    private val refresher: TokenRefresher,
    private val store: SessionStorage,
    private val sessionBus: SessionBus,
    private val cleaner: SessionLocalStore,
) : Authenticator {
    private val refreshMutex = Mutex()

    override fun authenticate(route: Route?, response: Response): Request? {
        var challenges = if (response.code == 401) 1 else 0
        var prior = response.priorResponse
        while (prior != null) {
            if (prior.code == 401) challenges += 1
            prior = prior.priorResponse
        }
        if (challenges >= 2) return null

        val failedAuthorization = response.request.header("Authorization") ?: return null
        val failedToken = failedAuthorization.removePrefix("Bearer ").trim()
        val originSessionId = response.request.tag(SessionRequestTag::class.java)?.sessionId
            ?: tokens.sessionId

        return runBlocking {
            refreshMutex.withLock {
                val action = tokens.mutex.withLock {
                    if (tokens.sessionId != originSessionId) {
                        AuthAction.Stop
                    } else {
                        val current = tokens.accessToken
                        if (!current.isNullOrBlank() && current != failedToken) {
                            AuthAction.Retry(response.request.withBearer(current))
                        } else {
                            val refresh = tokens.refreshToken
                            if (refresh.isNullOrBlank()) {
                                revokeInsideLock(originSessionId)
                                AuthAction.Stop
                            } else {
                                AuthAction.Refresh(refresh)
                            }
                        }
                    }
                }
                when (action) {
                    AuthAction.Stop -> null
                    is AuthAction.Retry -> action.request
                    is AuthAction.Refresh -> when (refresher.refreshSync(action.refreshToken, originSessionId)) {
                        RefreshOutcome.REFRESHED -> tokens.mutex.withLock {
                            if (tokens.sessionId != originSessionId) {
                                null
                            } else {
                                val renewed = tokens.accessToken
                                if (renewed.isNullOrBlank()) null else response.request.withBearer(renewed)
                            }
                        }
                        // why: un timeout o un 5xx del refresh es transitorio; cerrar la sesión ahí
                        // obligaría a reingresar por una caída del servidor — #6
                        RefreshOutcome.INCONCLUSIVE -> null
                        RefreshOutcome.REJECTED -> {
                            tokens.mutex.withLock { revokeInsideLock(originSessionId) }
                            null
                        }
                    }
                }
            }
        }
    }

    private suspend fun revokeInsideLock(originSessionId: Long) {
        if (tokens.sessionId != originSessionId) return
        tokens.advanceSession()
        signOutCleanup(
            tokens = tokens,
            store = store,
            cleaner = cleaner,
            signedOutSessionId = originSessionId,
            clearLocalData = true,
        )
        sessionBus.notifyRevoked(originSessionId)
    }

    private fun Request.withBearer(token: String): Request =
        newBuilder().header("Authorization", "Bearer $token").build()

    private sealed interface AuthAction {
        data object Stop : AuthAction

        data class Retry(val request: Request) : AuthAction

        data class Refresh(val refreshToken: String) : AuthAction
    }
}
