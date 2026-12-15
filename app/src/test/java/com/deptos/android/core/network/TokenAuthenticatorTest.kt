package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.StoredSession
import com.deptos.android.domain.model.UserAccount
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenAuthenticatorTest {
    private fun unauthorized(
        token: String,
        prior: Response? = null,
        tag: SessionRequestTag? = null,
    ): Response {
        val builder = Request.Builder()
            .url("https://deptos.local/api/v1/realm")
            .header("Authorization", "Bearer $token")
        if (tag != null) builder.tag(SessionRequestTag::class.java, tag)
        val request = builder.build()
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
        store: FakeStore = FakeStore(),
        bus: SessionBus = SessionBus(),
        localStore: FakeLocalStore = FakeLocalStore(),
    ) = TokenAuthenticator(tokens, refresher, store, bus, localStore)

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
        val store = FakeStore()
        val bus = SessionBus()
        val localStore = FakeLocalStore()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REJECTED
        }

        val retried = authenticator(tokens, refresher, store, bus, localStore).authenticate(null, unauthorized("viejo"))

        assertNull(retried)
        assertNull(tokens.accessToken)
        assertEquals(true, store.cleared)
        assertEquals(1L, bus.revoked.value.sequence)
        assertEquals(0L, bus.revoked.value.sessionId)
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
        assertEquals(1L, bus.revoked.value.sequence)
    }

    @Test
    fun `un refresh no concluyente no revoca la sesion`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val store = FakeStore()
        val bus = SessionBus()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.INCONCLUSIVE
        }

        assertNull(authenticator(tokens, refresher, store, bus).authenticate(null, unauthorized("viejo")))
        assertEquals("viejo", tokens.accessToken)
        assertEquals(false, store.cleared)
        assertEquals(0L, bus.revoked.value.sequence)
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
    fun `una respuesta sin header Authorization no llama al refresher`() {
        val tokens = SessionTokens().apply { set("viejo", "refresh-1") }
        val request = Request.Builder().url("https://deptos.local/api/v1/realm").build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
        val calls = AtomicInteger(0)
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String): RefreshOutcome {
                calls.incrementAndGet()
                return RefreshOutcome.REFRESHED
            }
        }

        assertNull(authenticator(tokens, refresher).authenticate(null, response))
        assertEquals(0, calls.get())
    }

    @Test
    fun `un refresh rechazado tardio no revoca una cuenta nueva`() {
        val tokens = SessionTokens().apply { beginSession("viejo", "refresh-1") }
        val origin = tokens.sessionId
        val store = FakeStore()
        val bus = SessionBus()
        val localStore = FakeLocalStore()
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REJECTED

            override fun refreshSync(refreshToken: String, sessionId: Long): RefreshOutcome {
                tokens.advanceSession()
                tokens.set("nuevo", "refresh-2")
                return RefreshOutcome.REJECTED
            }
        }

        val result = authenticator(tokens, refresher, store, bus, localStore)
            .authenticate(null, unauthorized("viejo", tag = SessionRequestTag(origin)))

        assertNull(result)
        assertEquals("nuevo", tokens.accessToken)
        assertEquals("refresh-2", tokens.refreshToken)
        assertEquals(0L, bus.revoked.value.sequence)
        assertFalse(store.cleared)
        assertEquals(0, localStore.clearCalls)
    }

    @Test
    fun `no reintenta una peticion con el token de otra cuenta`() {
        val tokens = SessionTokens().apply { beginSession("viejo", "refresh-1") }
        val origin = tokens.sessionId
        tokens.advanceSession()
        tokens.set("cuenta-b", "refresh-b")
        val calls = AtomicInteger(0)
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String): RefreshOutcome {
                calls.incrementAndGet()
                return RefreshOutcome.REFRESHED
            }
        }

        val result = authenticator(tokens, refresher)
            .authenticate(null, unauthorized("viejo", tag = SessionRequestTag(origin)))

        assertNull(result)
        assertEquals(0, calls.get())
        assertEquals("cuenta-b", tokens.accessToken)
        assertEquals("refresh-b", tokens.refreshToken)
    }

    @Test
    fun `revoca y publica aunque falle la limpieza persistente`() {
        val tokens = SessionTokens().apply {
            beginSession("viejo", "refresh-1")
            set("viejo", null)
        }
        val origin = tokens.sessionId
        val store = FakeStore().apply { failClear = true }
        val bus = SessionBus()
        val localStore = FakeLocalStore().apply { failClear = true }
        val refresher = object : TokenRefresher {
            override fun refreshSync(refreshToken: String) = RefreshOutcome.REJECTED
        }

        val result = authenticator(tokens, refresher, store, bus, localStore)
            .authenticate(null, unauthorized("viejo", tag = SessionRequestTag(origin)))

        assertNull(result)
        assertNull(tokens.accessToken)
        assertEquals(1L, bus.revoked.value.sequence)
        assertEquals(origin, bus.revoked.value.sessionId)
        assertEquals(origin, store.signOutPending)
        assertTrue(store.localCleanupPending)
        assertTrue(store.clearCalls > 0)
        assertEquals(1, localStore.clearCalls)
    }
}

private class FakeStore : SessionStorage {
    var stored: StoredSession? = null
    var cleared = false
    var clearCalls = 0
    var failClear = false
    var signOutPending: Long? = null
    var localCleanupPending = false

    override suspend fun read(): StoredSession? = stored

    override suspend fun write(session: StoredSession) {
        stored = session
        signOutPending = null
    }

    override suspend fun updateTokens(accessToken: String, refreshToken: String) {
        stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
    }

    override suspend fun clearStored() {
        clearCalls += 1
        if (failClear) throw java.io.IOException("storage caido")
        cleared = true
        stored = null
        signOutPending = null
    }

    override suspend fun markSignOutPending(sessionId: Long) {
        signOutPending = sessionId
    }

    override suspend fun pendingSignOutSessionId(): Long? = signOutPending

    override suspend fun clearSignOutPending() {
        signOutPending = null
    }

    override suspend fun markLocalDataCleanupPending() {
        localCleanupPending = true
    }

    override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

    override suspend fun clearLocalDataCleanupPending() {
        localCleanupPending = false
    }
}

private class FakeLocalStore : SessionLocalStore {
    var clearCalls = 0
    var failClear = false

    override suspend fun cacheUser(user: UserAccount) = Unit

    override suspend fun clearLocalData() {
        clearCalls += 1
        if (failClear) throw java.io.IOException("room caido")
    }
}
