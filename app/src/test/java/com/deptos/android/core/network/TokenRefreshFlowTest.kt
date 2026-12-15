package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionRepository
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.StoredSession
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.testing.FakeSessionLocalStore
import com.deptos.android.testing.MemoryServerUrlStorage
import com.deptos.android.testing.MemorySessionStorage
import com.deptos.android.testing.TestData
import com.deptos.android.testing.authedClient
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.realmJson
import com.deptos.android.testing.testJson
import com.deptos.android.testing.tokenJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

@OptIn(ExperimentalCoroutinesApi::class)
class TokenRefreshFlowTest {
    private lateinit var server: MockWebServer
    private lateinit var api: DeptosApi
    private lateinit var plainApi: DeptosApi
    private lateinit var tokens: SessionTokens
    private val store = MemorySessionStorage()
    private val bus = SessionBus()
    private val cleaner = FakeSessionLocalStore()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokens = SessionTokens().apply { set(TestData.accessToken, TestData.refreshToken) }
        store.stored = StoredSession(
            accessToken = TestData.accessToken,
            refreshToken = TestData.refreshToken,
            userJson = testJson.encodeToString(
                com.deptos.android.data.remote.dto.MeDto(id = 1, email = TestData.email, role = "owner"),
            ),
        )
        plainApi = deptosApi(server.url("/"))
        val refresher = RetrofitTokenRefresher(plainApi, tokens, store)
        val authenticator = TokenAuthenticator(tokens, refresher, store, bus, cleaner)
        api = deptosApi(server.url("/"), authedClient(tokens, authenticator))
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `un 401 renueva el token y reintenta la peticion original`() = runBlocking {
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = tokenJson(accessToken = "nuevo-access", refreshToken = "nuevo-refresh")))
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson()))

        val realm = api.realm()

        assertEquals(TestData.realmName, realm.name)
        assertEquals("nuevo-access", tokens.accessToken)
        assertEquals("nuevo-refresh", tokens.refreshToken)
        assertEquals("nuevo-access", store.stored?.accessToken)

        val first = server.takeRequest()
        val refresh = server.takeRequest()
        val retried = server.takeRequest()
        assertEquals("/api/v1/realm", first.target)
        assertEquals("Bearer ${TestData.accessToken}", first.headers["Authorization"])
        assertEquals("/api/v1/auth/refresh", refresh.target)
        assertTrue(refresh.bodyText().contains(TestData.refreshToken))
        assertEquals("Bearer nuevo-access", retried.headers["Authorization"])
        assertEquals(0L, bus.revoked.value.sequence)
        assertEquals(0, cleaner.clearCalls)
    }

    @Test
    fun `si el refresh es rechazado se limpia la sesion y no se reintenta`() = runBlocking {
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("REFRESH_INVALID", "Refresh revocado")))

        val failure = runCatching { api.realm() }.exceptionOrNull()

        assertTrue(failure is HttpException)
        assertEquals(401, (failure as HttpException).code())
        assertNull(tokens.accessToken)
        assertNull(store.stored)
        assertEquals(1L, bus.revoked.value.sequence)
        assertEquals(1, cleaner.clearCalls)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `un 5xx del refresh no revoca la sesion`() = runBlocking {
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))
        server.enqueue(MockResponse(code = 503, headers = jsonHeaders(), body = "{}"))

        val failure = runCatching { api.realm() }.exceptionOrNull()

        assertNotNull(failure)
        assertEquals(TestData.accessToken, tokens.accessToken)
        assertNotNull(store.stored)
        assertEquals(0L, bus.revoked.value.sequence)
        assertEquals(0, cleaner.clearCalls)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `sin refresh token guardado se limpia la sesion sin llamar al endpoint`() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val repository = SessionRepository(
                api = api,
                plainApi = plainApi,
                store = store,
                tokens = tokens,
                endpoint = ApiEndpoint(),
                serverUrlStore = MemoryServerUrlStorage(),
                json = testJson,
                sessionBus = bus,
                cleaner = cleaner,
            )
            tokens.set(TestData.accessToken, null)
            store.stored = null
            server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))

            runCatching { api.realm() }

            withTimeout(2_000) { repository.state.first { it is SessionState.LoggedOut } }
            assertEquals(1, server.requestCount)
            assertNull(tokens.accessToken)
            assertEquals(1L, bus.revoked.value.sequence)
            assertEquals(1, cleaner.clearCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `si falla guardar tokens rotados no publica en memoria`() = runBlocking {
        val base = MemorySessionStorage().apply {
            stored = StoredSession("viejo", "refresh-viejo", "{}")
        }
        var attempts = 0
        val failingStore = object : SessionStorage by base {
            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                attempts += 1
                throw java.io.IOException("disco lleno")
            }
        }
        tokens.set("viejo", "refresh-viejo")
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = "nuevo-access", refreshToken = "nuevo-refresh"),
            ),
        )

        val outcome = RetrofitTokenRefresher(plainApi, tokens, failingStore)
            .refreshSync("refresh-viejo", tokens.sessionId)

        assertEquals(RefreshOutcome.INCONCLUSIVE, outcome)
        assertEquals(1, attempts)
        assertEquals("viejo", tokens.accessToken)
        assertEquals("refresh-viejo", tokens.refreshToken)
        assertEquals("viejo", base.stored?.accessToken)
    }

    @Test
    fun `persiste tokens rotados antes de publicarlos en memoria`() = runBlocking {
        val base = MemorySessionStorage().apply {
            stored = StoredSession("viejo", "refresh-viejo", "{}")
        }
        var memoryDuringSave: String? = null
        val storeHook = object : SessionStorage by base {
            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                memoryDuringSave = tokens.accessToken
                base.updateTokens(accessToken, refreshToken)
            }
        }
        tokens.set("viejo", "refresh-viejo")
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = "nuevo-access", refreshToken = "nuevo-refresh"),
            ),
        )

        val outcome = RetrofitTokenRefresher(plainApi, tokens, storeHook)
            .refreshSync("refresh-viejo", tokens.sessionId)

        assertEquals(RefreshOutcome.REFRESHED, outcome)
        assertEquals("viejo", memoryDuringSave)
        assertEquals("nuevo-access", tokens.accessToken)
        assertEquals("nuevo-access", base.stored?.accessToken)
        assertEquals("nuevo-refresh", base.stored?.refreshToken)
    }
}
