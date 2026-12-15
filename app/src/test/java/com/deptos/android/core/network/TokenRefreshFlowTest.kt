package com.deptos.android.core.network

import com.deptos.android.core.session.SessionBus
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.session.StoredSession
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.testing.FakeSessionLocalStore
import com.deptos.android.testing.MemorySessionStorage
import com.deptos.android.testing.TestData
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.authedClient
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.realmJson
import com.deptos.android.testing.testJson
import com.deptos.android.testing.tokenJson
import kotlinx.coroutines.runBlocking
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

class TokenRefreshFlowTest {
    private lateinit var server: MockWebServer
    private lateinit var api: DeptosApi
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
        val plain = deptosApi(server.url("/"))
        val refresher = RetrofitTokenRefresher(plain, tokens, store)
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
        assertEquals(0, bus.revoked.value)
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
        assertEquals(1, bus.revoked.value)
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
        assertEquals(0, bus.revoked.value)
        assertEquals(0, cleaner.clearCalls)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `sin refresh token guardado se limpia la sesion sin llamar al endpoint`() = runBlocking {
        tokens.set(TestData.accessToken, null)
        store.stored = null
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))

        runCatching { api.realm() }

        assertEquals(1, server.requestCount)
        assertNull(tokens.accessToken)
        assertEquals(1, bus.revoked.value)
        assertEquals(SessionState.LoggedOut, SessionState.LoggedOut)
    }
}
