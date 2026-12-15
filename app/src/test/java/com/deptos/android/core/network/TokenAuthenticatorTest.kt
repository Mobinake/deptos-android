package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.domain.model.UserAccount
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TokenAuthenticatorTest {
    private fun unauthorized(token: String, prior: Response? = null): Response {
        val request = Request.Builder()
            .url("https://deptos.local/api/v1/realm")
            .header("Authorization", "Bearer $token")
            .build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .apply { prior?.let { priorResponse(it) } }
            .build()
    }

    private fun authenticator(
        tokens: SessionTokens,
        refresher: TokenRefresher,
        cleaner: FakeCleaner = FakeCleaner(),
        bus: SessionBus = SessionBus(),
        localStore: FakeLocalStore = FakeLocalStore(),
    ) = TokenAuthenticator(tokens, refresher, cleaner, bus, localStore)

    @Test
    fun `renueva el token y reintenta con el nuevo`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String): RefreshOutcome {
                tokens.set("nuevo", "refresh-2")
                return RefreshOutcome.REFRESHED
            }
        }

        val retried = authenticator(tokens, refresher).authenticate(null, unauthorized("viejo"))

        assertNotNull(retried)
        assertEquals("Bearer nuevo", retried?.header("Authorization"))
    }

    @Test
    fun `sin refresh token limpia la sesion y no reintenta`() {
        val tokens = SessionTokens().apply { set("viejo", null) }
        val cleaner = FakeCleaner()
        val bus = SessionBus()
        val localStore = FakeLocalStore()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REJECTED
        }

        assertNull(authenticator(tokens, refresher, cleaner, bus, localStore).authenticate(null, unauthorized("viejo")))
        assertNull(tokens.accessToken)
        assertEquals(true, cleaner.cleared)
        assertEquals(1, bus.revoked.value)
        assertEquals(1, localStore.clearCalls)
    }

    @Test
    fun `un refresh rechazado revoca la sesion`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val bus = SessionBus()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REJECTED
        }

        assertNull(authenticator(tokens, refresher, bus = bus).authenticate(null, unauthorized("viejo")))
        assertEquals(1, bus.revoked.value)
    }

    @Test
    fun `un refresh no concluyente no revoca la sesion`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val cleaner = FakeCleaner()
        val bus = SessionBus()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.INCONCLUSIVE
        }

        assertNull(authenticator(tokens, refresher, cleaner, bus).authenticate(null, unauthorized("viejo")))
        assertEquals("viejo", tokens.accessToken)
        assertEquals(false, cleaner.cleared)
        assertEquals(0, bus.revoked.value)
    }

    @Test
    fun `dos 401 concurrentes disparan un solo refresh`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val calls = AtomicInteger(0)
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String): RefreshOutcome {
                calls.incrementAndGet()
                Thread.sleep(100)
                tokens.set("nuevo", "refresh-2")
                return RefreshOutcome.REFRESHED
            }
        }
        val authenticator = authenticator(tokens, refresher)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val start = CountDownLatch(1)
            val results = List(2) {
                pool.submit<Request?> {
                    start.await()
                    authenticator.authenticate(null, unauthorized("viejo"))
                }
            }
            start.countDown()

            val retried = results.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, calls.get())
            assertEquals(listOf("Bearer nuevo", "Bearer nuevo"), retried.map { it?.header("Authorization") })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `un 401 tras redirect renueva una vez y corta si el retry vuelve a dar 401`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val calls = AtomicInteger(0)
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String): RefreshOutcome {
                calls.incrementAndGet()
                tokens.set("nuevo", "refresh-2")
                return RefreshOutcome.REFRESHED
            }
        }
        val authenticator = authenticator(tokens, refresher)
        val redirect = Response.Builder()
            .request(Request.Builder().url("https://deptos.local/api/v1/realm").build())
            .protocol(Protocol.HTTP_1_1)
            .code(302)
            .message("Found")
            .build()
        val first401 = unauthorized("viejo", prior = redirect)

        val retried = authenticator.authenticate(null, first401)

        assertNotNull(retried)
        assertEquals("Bearer nuevo", retried?.header("Authorization"))
        assertEquals(1, calls.get())

        val second401 = unauthorized("nuevo", prior = first401)
        assertNull(authenticator.authenticate(null, second401))
        assertEquals(1, calls.get())
    }

    @Test
    fun `una respuesta sin header Authorization no se reintenta`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val request = Request.Builder().url("https://deptos.local/api/v1/realm").build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()

        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REFRESHED
        }

        assertNull(authenticator(tokens, refresher).authenticate(null, response))
    }
}

private class FakeCleaner : SessionCleaner {
    var cleared = false

    override suspend fun clearStored() {
        cleared = true
    }
}

private class FakeLocalStore : SessionLocalStore {
    var clearCalls = 0

    override suspend fun cacheUser(user: UserAccount) = Unit

    override suspend fun clearLocalData() {
        clearCalls += 1
    }
}
