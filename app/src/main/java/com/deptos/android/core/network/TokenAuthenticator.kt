package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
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
}

@Singleton
class TokenAuthenticator @Inject constructor(
    private val tokens: SessionTokens,
    private val refresher: TokenRefresher,
    private val store: SessionCleaner,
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

        return runBlocking {
            refreshMutex.withLock {
                val current = tokens.accessToken
                if (!current.isNullOrBlank() && current != failedToken) {
                    return@withLock response.request.withBearer(current)
                }
                val refresh = tokens.refreshToken
                if (refresh.isNullOrBlank()) {
                    revokeSession()
                    return@withLock null
                }
                when (refresher.refreshSync(refresh)) {
                    RefreshOutcome.REFRESHED -> {
                        val renewed = tokens.accessToken ?: return@withLock null
                        response.request.withBearer(renewed)
                    }
                    // why: un timeout o un 5xx del refresh es transitorio; cerrar la sesión ahí
                    // obligaría a reingresar por una caída del servidor — #6
                    RefreshOutcome.INCONCLUSIVE -> null
                    RefreshOutcome.REJECTED -> {
                        revokeSession()
                        null
                    }
                }
            }
        }
    }

    private suspend fun revokeSession() {
        tokens.clear()
        store.clearStored()
        cleaner.clearLocalData()
        sessionBus.notifyRevoked()
    }

    private fun Request.withBearer(token: String): Request =
        newBuilder().header("Authorization", "Bearer $token").build()
}
