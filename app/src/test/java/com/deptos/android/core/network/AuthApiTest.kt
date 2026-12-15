package com.deptos.android.core.network

import com.deptos.android.data.remote.dto.LoginRequestDto
import com.deptos.android.data.remote.dto.SignupRequestDto
import com.deptos.android.testing.TestData
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.tokenJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

class AuthApiTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    private fun api() = deptosApi(server.url("/"))

    @Test
    fun `login exitoso devuelve tokens y perfil`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = tokenJson()))

        val response = api().login(LoginRequestDto(TestData.email, TestData.password))

        assertEquals(TestData.accessToken, response.accessToken)
        assertEquals(TestData.refreshToken, response.refreshToken)
        assertEquals(10, response.user?.realmId)

        val request = server.takeRequest()
        assertEquals("/api/v1/auth/login", request.target)
        assertTrue(request.bodyText().contains("\"email\""))
        assertTrue(request.bodyText().contains(TestData.email))
    }

    @Test
    fun `login 401 expone credenciales invalidas`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 401,
                headers = jsonHeaders(),
                body = errorJson("INVALID_CREDENTIALS", "Email o contraseña incorrectos"),
            ),
        )

        val failure = runCatching { api().login(LoginRequestDto(TestData.email, TestData.password)) }
            .exceptionOrNull()!!

        // El cuerpo de error se lee una sola vez: primero el parseo, después el mapeo.
        val body = (failure as HttpException).response()!!.errorBody()!!.string()
        val payload = parseError(body)
        assertEquals("INVALID_CREDENTIALS", payload?.code)
        assertEquals("Email o contraseña incorrectos", payload?.message)
        assertTrue(failure.toApiFailure() is ApiFailure.Unauthorized)
    }

    @Test
    fun `login 429 expone Retry-After en segundos`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 429,
                headers = Headers.headersOf("Content-Type", "application/json", "Retry-After", "300"),
                body = errorJson("LOGIN_LOCKED", "Demasiados intentos fallidos"),
            ),
        )

        val failure = runCatching { api().login(LoginRequestDto(TestData.email, TestData.password)) }
            .exceptionOrNull()!!

        val mapped = failure.toApiFailure()
        assertTrue(mapped is ApiFailure.LockedOut)
        assertEquals(300, (mapped as ApiFailure.LockedOut).retryAfterSeconds)
    }

    @Test
    fun `signup status abierto se lee sin autenticacion`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = """{"open": true}"""))

        assertTrue(api().signupStatus().open)
        assertEquals("/api/v1/auth/signup/status", server.takeRequest().target)
    }

    @Test
    fun `signup status cerrado devuelve false`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = """{"open": false}"""))

        assertEquals(false, api().signupStatus().open)
    }

    @Test
    fun `signup envia los datos del owner y la organizacion`() = runBlocking {
        server.enqueue(MockResponse(code = 201, headers = jsonHeaders(), body = tokenJson()))

        val response = api().signup(
            SignupRequestDto(
                email = TestData.email,
                password = TestData.password,
                firstname = "Dueño",
                lastname = "Org",
                name = TestData.realmName,
            ),
        )

        assertEquals(TestData.accessToken, response.accessToken)
        val body = server.takeRequest().bodyText()
        assertTrue(body, body.contains("\"name\":\"${TestData.realmName}\""))
        assertFalse(body, body.contains("realm_name"))
    }

    @Test
    fun `signup cerrado se traduce a forbidden con el mensaje del contrato`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 403,
                headers = jsonHeaders(),
                body = errorJson("SIGNUP_CLOSED", "El alta inicial ya está cerrada"),
            ),
        )

        val failure = runCatching {
            api().signup(
                SignupRequestDto(TestData.email, TestData.password, "Dueño", "Org", TestData.realmName),
            )
        }.exceptionOrNull()!!

        val mapped = failure.toApiFailure()
        assertTrue(mapped is ApiFailure.Forbidden)
        assertEquals("El alta inicial ya está cerrada", (mapped as ApiFailure.Forbidden).detail)
    }

    @Test
    fun `422 se traduce a validacion con code y detalle`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 422,
                headers = jsonHeaders(),
                body = errorJson("VALIDATION_ERROR", "El email ya está registrado"),
            ),
        )

        val failure = runCatching {
            api().signup(
                SignupRequestDto(TestData.email, TestData.password, "Dueño", "Org", TestData.realmName),
            )
        }.exceptionOrNull()!!

        val mapped = failure.toApiFailure()
        assertTrue(mapped is ApiFailure.Validation)
        assertEquals("VALIDATION_ERROR", (mapped as ApiFailure.Validation).code)
        assertEquals("El email ya está registrado", mapped.detail)
    }
}
