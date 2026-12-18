package com.deptos.android.core.session

import com.deptos.android.core.network.ApiEndpoint
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.AuthInterceptor
import com.deptos.android.core.network.RetrofitTokenRefresher
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.TokenAuthenticator
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.MeDto
import com.deptos.android.data.remote.dto.SignupStatusDto
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.testing.FakeSessionLocalStore
import com.deptos.android.testing.MemoryServerUrlStorage
import com.deptos.android.testing.MemorySessionStorage
import com.deptos.android.testing.TestData
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.authedClient
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.meJson
import com.deptos.android.testing.testJson
import com.deptos.android.testing.tokenJson
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var api: DeptosApi
    private lateinit var plainApi: DeptosApi
    private val store = MemorySessionStorage()
    private val tokens = SessionTokens()
    private val endpoint = ApiEndpoint()
    private val urls = MemoryServerUrlStorage()
    private val bus = SessionBus()
    private val cleaner = FakeSessionLocalStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer()
        server.start()
        endpoint.override(server.url("/").toString())
        plainApi = deptosApi(server.url("/"))
        val refresher = RetrofitTokenRefresher(plainApi, tokens, store)
        val authenticator = TokenAuthenticator(tokens, refresher, store, bus, cleaner)
        api = deptosApi(server.url("/"), authedClient(tokens, authenticator))
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
        Dispatchers.resetMain()
    }

    private fun repository() = SessionRepository(
        api = api,
        plainApi = plainApi,
        store = store,
        tokens = tokens,
        endpoint = endpoint,
        serverUrlStore = urls,
        json = testJson,
        sessionBus = bus,
        cleaner = cleaner,
    )

    @Test
    fun `bootstrap sin sesion guardada queda logged out sin llamar al backend`() = runBlocking {
        val repository = repository()

        repository.bootstrap()

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `login exitoso guarda sesion tokens y cache local`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = tokenJson()))
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson()))
        val repository = repository()

        val result = repository.login(TestData.email, TestData.password)

        assertTrue(result.isSuccess)
        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(10, (session as SessionState.LoggedIn).user.realmId)
        assertEquals(TestData.accessToken, tokens.accessToken)
        assertNotNull(store.stored)
        assertTrue(store.stored!!.userJson.contains("\"role\""))
        assertNotNull(cleaner.cached)

        val loginRequest = server.takeRequest()
        assertEquals("/api/v1/auth/login", loginRequest.target)
        val meRequest = server.takeRequest()
        assertEquals("/api/v1/auth/me", meRequest.target)
        assertEquals("Bearer ${TestData.accessToken}", meRequest.headers["Authorization"])
    }

    @Test
    fun `login 401 devuelve credenciales invalidas y no guarda sesion`() = runBlocking {
        server.enqueue(
            MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("INVALID_CREDENTIALS", "Email o contraseña incorrectos")),
        )
        val repository = repository()

        val result = repository.login(TestData.email, TestData.password)

        assertTrue(result.exceptionOrNull() is ApiFailure.InvalidCredentials)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
    }

    @Test
    fun `login 429 se propaga como lockout con Retry-After`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 429,
                headers = okhttp3.Headers.headersOf("Content-Type", "application/json", "Retry-After", "60"),
                body = errorJson("LOGIN_LOCKED", "Demasiados intentos"),
            ),
        )
        val repository = repository()

        val result = repository.login(TestData.email, TestData.password)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.LockedOut)
        assertEquals(60, (failure as ApiFailure.LockedOut).retryAfterSeconds)
    }

    @Test
    fun `bootstrap con sesion guardada refresca el perfil desde me`() = runBlocking {
        store.stored = StoredSession(
            accessToken = TestData.accessToken,
            refreshToken = TestData.refreshToken,
            userJson = meJson(permissions = emptyList()),
        )
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson(permissions = listOf("realm.manage"))))
        val repository = repository()

        repository.bootstrap()

        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertTrue((session as SessionState.LoggedIn).user.hasPermission("realm.manage"))
        assertTrue(store.stored!!.userJson.contains("realm.manage"))
    }

    @Test
    fun `bootstrap con me desautorizado limpia la sesion local`() = runBlocking {
        store.stored = StoredSession(
            accessToken = TestData.accessToken,
            refreshToken = "refresh-vencido",
            userJson = meJson(),
        )
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("REFRESH_INVALID", "Revocado")))
        val repository = repository()

        repository.bootstrap()

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertTrue(cleaner.clearCalls >= 1)
    }

    @Test
    fun `logout revoca el refresh token y limpia la sesion`() = runBlocking {
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(MockResponse(code = 204))
        val repository = repository()

        repository.logout()

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
        assertEquals(1, cleaner.clearCalls)
        val request = server.takeRequest()
        assertEquals("/api/v1/auth/logout", request.target)
        assertTrue(request.bodyText().contains(TestData.refreshToken))
    }

    @Test
    fun `logout renueva el access vencido para revocar el refresh token`() = runBlocking {
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido")))
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = "nuevo-access", refreshToken = "nuevo-refresh"),
            ),
        )
        server.enqueue(MockResponse(code = 204))
        val repository = repository()

        repository.logout()

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        val first = server.takeRequest()
        assertEquals("/api/v1/auth/logout", first.target)
        assertEquals("Bearer ${TestData.accessToken}", first.headers["Authorization"])
        assertTrue(first.bodyText().contains(TestData.refreshToken))
        val refresh = server.takeRequest()
        assertEquals("/api/v1/auth/refresh", refresh.target)
        val retried = server.takeRequest()
        assertEquals("/api/v1/auth/logout", retried.target)
        assertEquals("Bearer nuevo-access", retried.headers["Authorization"])
        assertTrue(retried.bodyText().contains("nuevo-refresh"))
    }

    @Test
    fun `logout limpia la sesion aunque falle la limpieza de datos locales`() = runBlocking {
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(MockResponse(code = 204))
        val failingCleaner = object : SessionLocalStore {
            override suspend fun cacheUser(user: com.deptos.android.domain.model.UserAccount) = Unit

            override suspend fun clearLocalData() {
                throw IllegalStateException("falla limpieza")
            }
        }
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = store,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = failingCleaner,
        )

        val result = runCatching { repository.logout() }

        assertTrue(result.isFailure)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
    }

    @Test
    fun `cambio de contrasena exitoso cierra la sesion local`() = runBlocking {
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(MockResponse(code = 204))
        val repository = repository()

        val result = repository.changePassword(TestData.password, TestData.newPassword)

        assertTrue(result.isSuccess)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        val request = server.takeRequest()
        assertEquals("/api/v1/auth/change-password", request.target)
        assertTrue(request.bodyText().contains("current_password"))
        assertTrue(request.bodyText().contains("new_password"))
    }

    @Test
    fun `errores de validacion del cambio de clave llegan como Validation`() = runBlocking {
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(
            MockResponse(code = 422, headers = jsonHeaders(), body = errorJson("WEAK_PASSWORD", "La contraseña es demasiado corta")),
        )
        val repository = repository()

        val shortPassword = java.util.UUID.randomUUID().toString().take(4)
        val result = repository.changePassword(TestData.password, shortPassword)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Validation)
        assertEquals("WEAK_PASSWORD", (failure as ApiFailure.Validation).code)
    }

    @Test
    fun `signup status usa el endpoint publico`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = """{"open": true}"""))
        val repository = repository()

        val result = repository.signupOpen()

        assertEquals(true, result.getOrNull())
        assertEquals("/api/v1/auth/signup/status", server.takeRequest().target)
    }

    @Test
    fun `signup exitoso deja la sesion iniciada`() = runBlocking {
        server.enqueue(MockResponse(code = 201, headers = jsonHeaders(), body = tokenJson()))
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson()))
        val repository = repository()

        val result = repository.signup(
            SignupRequest(
                email = TestData.email,
                password = TestData.password,
                firstname = "Dueño",
                lastname = "Org",
                realmName = TestData.realmName,
            ),
        )

        assertTrue(result.isSuccess)
        assertTrue(repository.state.value is SessionState.LoggedIn)
        assertNotNull(store.stored)
        assertTrue(server.takeRequest().bodyText().contains(TestData.realmName))
    }

    @Test
    fun `overrideServerUrl persiste la url y la aplica al endpoint`() = runBlocking {
        val repository = repository()

        val applied = repository.overrideServerUrl("https://otro.example.test/")

        assertTrue(applied)
        assertEquals("https://otro.example.test/", urls.stored)
        assertEquals("otro.example.test", endpoint.baseUrl.host)
    }

    @Test
    fun `overrideServerUrl rechaza una url invalida`() = runBlocking {
        val repository = repository()

        val applied = repository.overrideServerUrl("no-es-una-url")

        assertEquals(false, applied)
        assertNull(urls.stored)
    }

    @Test
    fun `bootstrap reintenta si falla la lectura del storage y luego es idempotente`() = runBlocking {
        var failReads = 1
        val flakyStore = object : SessionStorage {
            var stored: StoredSession? = null
            var pending: Long? = null
            var localCleanupPending = false

            override suspend fun read(): StoredSession? {
                if (failReads > 0) {
                    failReads -= 1
                    throw java.io.IOException("storage caido")
                }
                return stored
            }

            override suspend fun write(session: StoredSession) {
                stored = session
                pending = null
            }

            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
            }

            override suspend fun clearStored() {
                stored = null
                pending = null
            }

            override suspend fun markSignOutPending(sessionId: Long) {
                pending = sessionId
            }

            override suspend fun pendingSignOutSessionId(): Long? = pending

            override suspend fun clearSignOutPending() {
                pending = null
            }

            override suspend fun markLocalDataCleanupPending() {
                localCleanupPending = true
            }

            override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

            override suspend fun clearLocalDataCleanupPending() {
                localCleanupPending = false
            }
        }
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = flakyStore,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.Loading)

        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedOut)

        repository.bootstrap()
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `login fallido tras instalar tokens restaura la sesion anterior`() = runBlocking {
        val oldAccess = "access-" + UUID.randomUUID()
        val oldRefresh = "refresh-" + UUID.randomUUID()
        store.stored = StoredSession(oldAccess, oldRefresh, meJson(id = 1))
        val repository = repository()
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1)))
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
            ),
        )
        server.enqueue(MockResponse(code = 500, headers = jsonHeaders(), body = errorJson("SERVER_ERROR", "Falla")))

        val result = repository.login(TestData.email, TestData.password)

        assertTrue(result.isFailure)
        assertEquals(oldAccess, tokens.accessToken)
        assertEquals(oldRefresh, tokens.refreshToken)
        assertEquals(oldAccess, store.stored?.accessToken)
        val state = repository.state.value
        assertTrue(state is SessionState.LoggedIn)
        assertEquals(1, (state as SessionState.LoggedIn).user.id)
    }

    @Test
    fun `signup fallido tras instalar tokens limpia la sesion parcial`() = runBlocking {
        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
            ),
        )
        server.enqueue(MockResponse(code = 500, headers = jsonHeaders(), body = errorJson("SERVER_ERROR", "Falla")))
        val repository = repository()

        val result = repository.signup(
            SignupRequest(
                email = TestData.email,
                password = TestData.password,
                firstname = "Dueño",
                lastname = "Org",
                realmName = TestData.realmName,
            ),
        )

        assertTrue(result.isFailure)
        assertNull(tokens.accessToken)
        assertNull(store.stored)
        assertTrue(repository.state.value is SessionState.LoggedOut)
    }

    @Test
    fun `signup fallido tras instalar tokens restaura la sesion anterior`() = runBlocking {
        val oldAccess = "access-" + UUID.randomUUID()
        val oldRefresh = "refresh-" + UUID.randomUUID()
        store.stored = StoredSession(oldAccess, oldRefresh, meJson(id = 1))
        val repository = repository()
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1)))
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
            ),
        )
        server.enqueue(MockResponse(code = 500, headers = jsonHeaders(), body = errorJson("SERVER_ERROR", "Falla")))

        val result = repository.signup(
            SignupRequest(
                email = TestData.email,
                password = TestData.password,
                firstname = "Dueño",
                lastname = "Org",
                realmName = TestData.realmName,
            ),
        )

        assertTrue(result.isFailure)
        assertEquals(oldAccess, tokens.accessToken)
        assertEquals(oldRefresh, tokens.refreshToken)
        assertEquals(oldAccess, store.stored?.accessToken)
        assertTrue(repository.state.value is SessionState.LoggedIn)
    }

    @Test
    fun `refreshProfile tardio no pisa un logout ocurrido mientras esperaba`() = runBlocking {
        val meEntered = CountDownLatch(1)
        val releaseMe = CountDownLatch(1)
        val meCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/me") -> {
                    if (meCalls.incrementAndGet() == 1) {
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson())
                    } else {
                        meEntered.countDown()
                        if (!releaseMe.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó /me")
                    }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = meJson(permissions = listOf("realm.view")),
                        )
                    }
                }
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                else -> MockResponse(code = 404)
            }
        }
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
        val repository = repository()
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val job = async(Dispatchers.IO) { repository.refreshProfile() }
        assertTrue(meEntered.await(5, TimeUnit.SECONDS))
        try {
            repository.logout()
            releaseMe.countDown()
            assertTrue(job.await().isSuccess)
        } finally {
            releaseMe.countDown()
        }

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
    }

    @Test
    fun `bootstrap tardio no revive la sesion tras logout`() = runBlocking {
        val meEntered = CountDownLatch(1)
        val releaseMe = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/me") -> {
                    meEntered.countDown()
                    if (!releaseMe.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó /me")
                    }
                    MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = meJson(permissions = listOf("realm.manage")),
                    )
                }
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                else -> MockResponse(code = 404)
            }
        }
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson(permissions = emptyList()))
        tokens.set(TestData.accessToken, TestData.refreshToken)
        val repository = repository()

        val job = async(Dispatchers.IO) { repository.bootstrap() }
        assertTrue(meEntered.await(5, TimeUnit.SECONDS))
        try {
            repository.logout()
            releaseMe.countDown()
            job.await()
        } finally {
            releaseMe.countDown()
        }

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
    }

    @Test
    fun `rollback de login tardio no restaura la sesion tras logout`() = runBlocking {
        val meEntered = CountDownLatch(1)
        val releaseMe = CountDownLatch(1)
        val meCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/login") ->
                    MockResponse(code = 200, headers = jsonHeaders(), body = tokenJson())
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                request.target.startsWith("/api/v1/auth/me") -> {
                    if (meCalls.incrementAndGet() == 1) {
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1))
                    } else {
                        meEntered.countDown()
                        if (!releaseMe.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó /me")
                    }
                        MockResponse(code = 500, headers = jsonHeaders(), body = errorJson("SERVER_ERROR", "Falla"))
                    }
                }
                else -> MockResponse(code = 404)
            }
        }
        val oldAccess = "access-" + UUID.randomUUID()
        val oldRefresh = "refresh-" + UUID.randomUUID()
        store.stored = StoredSession(oldAccess, oldRefresh, meJson(id = 1))
        val repository = repository()
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val job = async(Dispatchers.IO) { repository.login(TestData.email, TestData.password) }
        assertTrue(meEntered.await(5, TimeUnit.SECONDS))
        try {
            repository.logout()
            releaseMe.countDown()
            val result = job.await()
            assertTrue(result.isFailure)
        } finally {
            releaseMe.countDown()
        }

        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(store.stored)
        assertNull(tokens.accessToken)
    }

    @Test
    fun `refreshProfile tardio no limpia una sesion iniciada despues`() = runBlocking {
        val meEntered = CountDownLatch(1)
        val releaseMe = CountDownLatch(1)
        val meCalls = AtomicInteger(0)
        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/me") -> when (meCalls.incrementAndGet()) {
                    1 -> MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1))
                    2 -> {
                        meEntered.countDown()
                        if (!releaseMe.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó /me")
                    }
                        MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido"))
                    }
                    else -> MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 2))
                }
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                request.target.startsWith("/api/v1/auth/login") ->
                    MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
                    )
                else -> MockResponse(code = 404)
            }
        }
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson(id = 1))
        val apiWithoutAuthenticator = deptosApi(
            server.url("/"),
            OkHttpClient.Builder().addInterceptor(AuthInterceptor(tokens)).build(),
        )
        val repository = SessionRepository(
            api = apiWithoutAuthenticator,
            plainApi = plainApi,
            store = store,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val job = async(Dispatchers.IO) { repository.refreshProfile() }
        assertTrue(meEntered.await(5, TimeUnit.SECONDS))
        try {
            repository.logout()
            assertTrue(repository.login(TestData.email, TestData.password).isSuccess)
            releaseMe.countDown()
            assertTrue(job.await().isFailure)
        } finally {
            releaseMe.countDown()
        }

        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(2, (session as SessionState.LoggedIn).user.id)
        assertEquals(newAccess, store.stored?.accessToken)
        assertEquals(newAccess, tokens.accessToken)
    }

    @Test
    fun `logout publica logged out aunque falle limpiar el storage persistente`() = runBlocking {
        val failingStore = object : SessionStorage {
            var stored: StoredSession? = StoredSession(
                TestData.accessToken,
                TestData.refreshToken,
                meJson(),
            )
            var pending: Long? = null
            var localCleanupPending = false
            var clearAttempts = 0

            override suspend fun read(): StoredSession? = stored

            override suspend fun write(session: StoredSession) {
                stored = session
                pending = null
            }

            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
            }

            override suspend fun clearStored() {
                clearAttempts += 1
                throw java.io.IOException("storage caido")
            }

            override suspend fun markSignOutPending(sessionId: Long) {
                pending = sessionId
            }

            override suspend fun pendingSignOutSessionId(): Long? = pending

            override suspend fun clearSignOutPending() {
                pending = null
            }

            override suspend fun markLocalDataCleanupPending() {
                localCleanupPending = true
            }

            override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

            override suspend fun clearLocalDataCleanupPending() {
                localCleanupPending = false
            }
        }
        tokens.set(TestData.accessToken, TestData.refreshToken)
        server.enqueue(MockResponse(code = 204))
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = failingStore,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        val result = runCatching { repository.logout() }

        assertTrue(result.isFailure)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(tokens.accessToken)
        assertNotNull(failingStore.stored)
        assertNotNull(failingStore.pending)
        assertEquals(1, failingStore.clearAttempts)
    }

    @Test
    fun `si falla leer el snapshot el login falla sin tocar la sesion activa`() = runBlocking {
        val oldAccess = "access-" + UUID.randomUUID()
        val oldRefresh = "refresh-" + UUID.randomUUID()
        var failReads = false
        val storeWithFailure = object : SessionStorage {
            var stored: StoredSession? = StoredSession(oldAccess, oldRefresh, meJson(id = 1))
            var pending: Long? = null
            var localCleanupPending = false

            override suspend fun read(): StoredSession? {
                if (failReads) throw java.io.IOException("storage caido")
                return stored
            }

            override suspend fun write(session: StoredSession) {
                stored = session
                pending = null
            }

            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
            }

            override suspend fun clearStored() {
                stored = null
                pending = null
            }

            override suspend fun markSignOutPending(sessionId: Long) {
                pending = sessionId
            }

            override suspend fun pendingSignOutSessionId(): Long? = pending

            override suspend fun clearSignOutPending() {
                pending = null
            }

            override suspend fun markLocalDataCleanupPending() {
                localCleanupPending = true
            }

            override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

            override suspend fun clearLocalDataCleanupPending() {
                localCleanupPending = false
            }
        }
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1)))
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = storeWithFailure,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        failReads = true
        val requestsBefore = server.requestCount
        val result = repository.login(TestData.email, TestData.password)

        assertTrue(result.isFailure)
        assertTrue(repository.state.value is SessionState.LoggedIn)
        assertEquals(oldAccess, tokens.accessToken)
        assertEquals(oldAccess, storeWithFailure.stored?.accessToken)
        assertEquals(requestsBefore, server.requestCount)
    }

    @Test
    fun `un cambio de contrasena tardio no cierra la sesion de otra cuenta`() = runBlocking {
        val changeEntered = CountDownLatch(1)
        val releaseChange = CountDownLatch(1)
        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/me") -> {
                    val expected = if (request.headers["Authorization"] == "Bearer $newAccess") 2 else 1
                    MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = expected))
                }
                request.target.startsWith("/api/v1/auth/login") ->
                    MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
                    )
                request.target.startsWith("/api/v1/auth/change-password") -> {
                    changeEntered.countDown()
                    if (!releaseChange.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó change-password")
                    }
                    MockResponse(code = 204)
                }
                else -> MockResponse(code = 404)
            }
        }
        store.stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson(id = 1))
        val repository = repository()
        repository.bootstrap()
        assertTrue(repository.state.value is SessionState.LoggedIn)

        val change = async(Dispatchers.IO) { repository.changePassword(TestData.password, TestData.newPassword) }
        assertTrue(changeEntered.await(5, TimeUnit.SECONDS))
        try {
            assertTrue(repository.login(TestData.email, TestData.password).isSuccess)
            releaseChange.countDown()
            assertTrue(change.await().isSuccess)
        } finally {
            releaseChange.countDown()
        }

        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(2, (session as SessionState.LoggedIn).user.id)
        assertEquals(newAccess, tokens.accessToken)
        assertEquals(newAccess, store.stored?.accessToken)
    }

    @Test
    fun `login tardio no pisa una sesion creada por signup solapado`() = runBlocking {
        val loginMeEntered = CountDownLatch(1)
        val releaseLoginMe = CountDownLatch(1)
        val loginAccess = "access-" + UUID.randomUUID()
        val loginRefresh = "refresh-" + UUID.randomUUID()
        val signupAccess = "access-" + UUID.randomUUID()
        val signupRefresh = "refresh-" + UUID.randomUUID()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/login") ->
                    MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = loginAccess, refreshToken = loginRefresh),
                    )
                request.target.startsWith("/api/v1/auth/signup") ->
                    MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = signupAccess, refreshToken = signupRefresh),
                    )
                request.target.startsWith("/api/v1/auth/me") -> when (request.headers["Authorization"]) {
                    "Bearer $loginAccess" -> {
                        loginMeEntered.countDown()
                        if (!releaseLoginMe.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó /me de login")
                        }
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 1))
                    }
                    "Bearer $signupAccess" ->
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 2))
                    else -> MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido"))
                }
                else -> MockResponse(code = 404)
            }
        }
        val repository = repository()

        val login = async(Dispatchers.IO) { repository.login(TestData.email, TestData.password) }
        assertTrue(loginMeEntered.await(5, TimeUnit.SECONDS))
        val signupResult: Result<Unit>
        val loginResult: Result<Unit>
        try {
            signupResult = repository.signup(
                SignupRequest(
                    email = TestData.email,
                    password = TestData.password,
                    firstname = "Dueño",
                    lastname = "Org",
                    realmName = TestData.realmName,
                ),
            )
            releaseLoginMe.countDown()
            loginResult = login.await()
        } finally {
            releaseLoginMe.countDown()
        }

        assertTrue(signupResult.isSuccess)
        assertTrue(loginResult.isFailure)
        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(2, (session as SessionState.LoggedIn).user.id)
        assertEquals(signupAccess, tokens.accessToken)
        assertEquals(signupRefresh, store.stored?.refreshToken)
        assertEquals(signupAccess, store.stored?.accessToken)
    }

    @Test
    fun `signup tardio no pisa una sesion creada por login solapado`() = runBlocking {
        val signupMeEntered = CountDownLatch(1)
        val releaseSignupMe = CountDownLatch(1)
        val signupAccess = "access-" + UUID.randomUUID()
        val signupRefresh = "refresh-" + UUID.randomUUID()
        val loginAccess = "access-" + UUID.randomUUID()
        val loginRefresh = "refresh-" + UUID.randomUUID()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/signup") ->
                    MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = signupAccess, refreshToken = signupRefresh),
                    )
                request.target.startsWith("/api/v1/auth/login") ->
                    MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = tokenJson(accessToken = loginAccess, refreshToken = loginRefresh),
                    )
                request.target.startsWith("/api/v1/auth/me") -> when (request.headers["Authorization"]) {
                    "Bearer $signupAccess" -> {
                        signupMeEntered.countDown()
                        if (!releaseSignupMe.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó /me de signup")
                        }
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 3))
                    }
                    "Bearer $loginAccess" ->
                        MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 4))
                    else -> MockResponse(code = 401, headers = jsonHeaders(), body = errorJson("TOKEN_EXPIRED", "Token vencido"))
                }
                else -> MockResponse(code = 404)
            }
        }
        val repository = repository()

        val signup = async(Dispatchers.IO) {
            repository.signup(
                SignupRequest(
                    email = TestData.email,
                    password = TestData.password,
                    firstname = "Dueño",
                    lastname = "Org",
                    realmName = TestData.realmName,
                ),
            )
        }
        assertTrue(signupMeEntered.await(5, TimeUnit.SECONDS))
        val loginResult: Result<Unit>
        val signupResult: Result<Unit>
        try {
            loginResult = repository.login(TestData.email, TestData.password)
            releaseSignupMe.countDown()
            signupResult = signup.await()
        } finally {
            releaseSignupMe.countDown()
        }

        assertTrue(loginResult.isSuccess)
        assertTrue(signupResult.isFailure)
        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(4, (session as SessionState.LoggedIn).user.id)
        assertEquals(loginAccess, tokens.accessToken)
        assertEquals(loginRefresh, store.stored?.refreshToken)
        assertEquals(loginAccess, store.stored?.accessToken)
    }

    @Test
    fun `bootstrap limpia un sign out pendiente y no restaura la sesion vieja`() = runBlocking {
        val durable = object : SessionStorage {
            var stored: StoredSession? = StoredSession(TestData.accessToken, TestData.refreshToken, meJson())
            var pending: Long? = null
            var localCleanupPending = false
            var clearAttempts = 0
            var failingClears = 2

            override suspend fun read(): StoredSession? = stored

            override suspend fun write(session: StoredSession) {
                stored = session
                pending = null
            }

            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
            }

            override suspend fun clearStored() {
                clearAttempts += 1
                if (failingClears > 0) {
                    failingClears -= 1
                    throw java.io.IOException("storage caido")
                }
                stored = null
                pending = null
            }

            override suspend fun markSignOutPending(sessionId: Long) {
                pending = sessionId
            }

            override suspend fun pendingSignOutSessionId(): Long? = pending

            override suspend fun clearSignOutPending() {
                pending = null
            }

            override suspend fun markLocalDataCleanupPending() {
                localCleanupPending = true
            }

            override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

            override suspend fun clearLocalDataCleanupPending() {
                localCleanupPending = false
            }
        }
        val meRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                request.target.startsWith("/api/v1/auth/me") -> {
                    meRequests.incrementAndGet()
                    MockResponse(code = 200, headers = jsonHeaders(), body = meJson())
                }
                else -> MockResponse(code = 404)
            }
        }
        tokens.set(TestData.accessToken, TestData.refreshToken)
        val firstRepository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = durable,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        val logoutResult = runCatching { firstRepository.logout() }
        assertTrue(logoutResult.isFailure)
        assertNotNull(durable.pending)
        assertNotNull(durable.stored)

        val restarted = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = durable,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )
        restarted.bootstrap()
        assertTrue(restarted.state.value is SessionState.LoggedOut)
        assertNotNull(durable.stored)
        assertNotNull(durable.pending)
        assertEquals(0, meRequests.get())

        restarted.bootstrap()
        assertTrue(restarted.state.value is SessionState.LoggedOut)
        assertNull(durable.stored)
        assertNull(durable.pending)
        assertEquals(0, meRequests.get())
        assertEquals(3, durable.clearAttempts)
    }

    @Test
    fun `recuperacion de sign out pendiente se serializa con el login`() = runBlocking {
        val markerRead = CountDownLatch(1)
        val releaseMarker = CountDownLatch(1)
        val oldAccess = "access-" + UUID.randomUUID()
        val oldRefresh = "refresh-" + UUID.randomUUID()
        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        val hookedStore = object : SessionStorage {
            var stored: StoredSession? = StoredSession(oldAccess, oldRefresh, meJson(id = 1))
            var pending: Long? = 5L
            var localCleanupPending = false

            override suspend fun read(): StoredSession? = stored

            override suspend fun write(session: StoredSession) {
                stored = session
                pending = null
            }

            override suspend fun updateTokens(accessToken: String, refreshToken: String) {
                stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
            }

            override suspend fun clearStored() {
                stored = null
                pending = null
            }

            override suspend fun markSignOutPending(sessionId: Long) {
                pending = sessionId
            }

            override suspend fun pendingSignOutSessionId(): Long? {
                markerRead.countDown()
                if (!releaseMarker.await(5, TimeUnit.SECONDS)) {
                    throw AssertionError("No se liberó el marker de sign out")
                }
                return pending
            }

            override suspend fun clearSignOutPending() {
                pending = null
            }

            override suspend fun markLocalDataCleanupPending() {
                localCleanupPending = true
            }

            override suspend fun isLocalDataCleanupPending(): Boolean = localCleanupPending

            override suspend fun clearLocalDataCleanupPending() {
                localCleanupPending = false
            }
        }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/login") -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
                )
                request.target.startsWith("/api/v1/auth/me") ->
                    MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 2))
                else -> MockResponse(code = 404)
            }
        }
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = hookedStore,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        val bootstrap = async(Dispatchers.IO) { repository.bootstrap() }
        assertTrue(markerRead.await(5, TimeUnit.SECONDS))
        val login = async(Dispatchers.IO) { repository.login(TestData.email, TestData.password) }
        try {
            delay(150)
            assertTrue(repository.state.value is SessionState.Loading)
            assertEquals(0, server.requestCount)
            releaseMarker.countDown()
            bootstrap.await()
            assertTrue(login.await().isSuccess)
        } finally {
            releaseMarker.countDown()
        }

        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(2, (session as SessionState.LoggedIn).user.id)
        assertEquals(newAccess, tokens.accessToken)
        assertEquals(newAccess, hookedStore.stored?.accessToken)
        assertNull(hookedStore.pending)
    }

    @Test
    fun `clear local pendiente se reintenta antes de instalar una sesion nueva`() = runBlocking {
        val localStore = object : SessionLocalStore {
            var failClear = true
            var clearCalls = 0
            var cached: UserAccount? = null

            override suspend fun cacheUser(user: UserAccount) {
                cached = user
            }

            override suspend fun clearLocalData() {
                clearCalls += 1
                if (failClear) throw java.io.IOException("room caido")
                cached = null
            }
        }
        val localStorage = MemorySessionStorage().apply {
            stored = StoredSession(TestData.accessToken, TestData.refreshToken, meJson(id = 1))
        }
        val newAccess = "access-" + UUID.randomUUID()
        val newRefresh = "refresh-" + UUID.randomUUID()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/auth/logout") -> MockResponse(code = 204)
                request.target.startsWith("/api/v1/auth/login") -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = tokenJson(accessToken = newAccess, refreshToken = newRefresh),
                )
                request.target.startsWith("/api/v1/auth/me") ->
                    MockResponse(code = 200, headers = jsonHeaders(), body = meJson(id = 2))
                else -> MockResponse(code = 404)
            }
        }
        tokens.set(TestData.accessToken, TestData.refreshToken)
        val repository = SessionRepository(
            api = api,
            plainApi = plainApi,
            store = localStorage,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = localStore,
        )

        val logoutResult = runCatching { repository.logout() }
        assertTrue(logoutResult.isFailure)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(tokens.accessToken)
        assertNull(localStorage.stored)
        assertTrue(localStorage.localDataCleanupPending)
        assertEquals(1, localStore.clearCalls)

        val failedLogin = repository.login(TestData.email, TestData.password)
        assertTrue(failedLogin.isFailure)
        assertTrue(repository.state.value is SessionState.LoggedOut)
        assertNull(tokens.accessToken)
        assertNull(localStorage.stored)
        assertTrue(localStorage.localDataCleanupPending)
        assertEquals(2, localStore.clearCalls)

        localStore.failClear = false
        val loginResult = repository.login(TestData.email, TestData.password)
        assertTrue(loginResult.isSuccess)
        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertEquals(2, (session as SessionState.LoggedIn).user.id)
        assertEquals(newAccess, tokens.accessToken)
        assertEquals(newAccess, localStorage.stored?.accessToken)
        assertFalse(localStorage.localDataCleanupPending)
        assertEquals(3, localStore.clearCalls)
    }

    @Test
    fun `signupOpen propaga cancelacion`() = runBlocking {
        val cancellingPlain = object : DeptosApi by plainApi {
            override suspend fun signupStatus(): SignupStatusDto = throw CancellationException("cancelado")
        }
        val repository = SessionRepository(
            api = api,
            plainApi = cancellingPlain,
            store = store,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        val result = runCatching { repository.signupOpen() }

        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `bootstrap propaga cancelacion de me y no queda bootstrapped`() = runBlocking {
        val calls = AtomicInteger(0)
        val cancellingApi = object : DeptosApi by api {
            override suspend fun me(): MeDto {
                if (calls.incrementAndGet() == 1) {
                    throw CancellationException("cancelado")
                }
                return testJson.decodeFromString(meJson(id = 1, permissions = listOf("realm.manage")))
            }
        }
        store.stored = StoredSession(
            TestData.accessToken,
            TestData.refreshToken,
            meJson(id = 1, permissions = emptyList()),
        )
        val repository = SessionRepository(
            api = cancellingApi,
            plainApi = plainApi,
            store = store,
            tokens = tokens,
            endpoint = endpoint,
            serverUrlStore = urls,
            json = testJson,
            sessionBus = bus,
            cleaner = cleaner,
        )

        val first = runCatching { repository.bootstrap() }

        assertTrue(first.exceptionOrNull() is CancellationException)
        assertEquals(1, calls.get())

        repository.bootstrap()
        val session = repository.state.value
        assertTrue(session is SessionState.LoggedIn)
        assertTrue((session as SessionState.LoggedIn).user.hasPermission("realm.manage"))
        assertEquals(2, calls.get())
    }
}
