package com.deptos.android.data.repository

import com.deptos.android.core.network.SessionTokens
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.paymentMethodJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaymentMethodRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var tokens: SessionTokens
    private lateinit var repository: DefaultPaymentMethodRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokens = SessionTokens()
        repository = DefaultPaymentMethodRepository(deptosApi(server.url("/")), tokens)
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `refresh parsea catalogo estandar y custom y pide include_inactive`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" +
                    paymentMethodJson(id = 1, code = "transfer", name = "Transferencia", isStandard = true) +
                    "," +
                    paymentMethodJson(
                        id = 7,
                        code = "alias_sipap",
                        name = "Alias SIPAP",
                        isStandard = false,
                        active = false,
                    ) +
                    "]",
            ),
        )

        val result = repository.refresh()
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/realm/payment-methods?include_inactive=false", request.target)

        val methods = repository.observe().first()
        assertEquals(2, methods.size)
        assertEquals("transfer", methods[0].code)
        assertEquals("Transferencia", methods[0].name)
        assertTrue(methods[0].isStandard)
        assertTrue(methods[0].active)
        assertEquals(7, methods[1].id)
        assertEquals("alias_sipap", methods[1].code)
        assertEquals("Alias SIPAP", methods[1].name)
        assertFalse(methods[1].isStandard)
        assertFalse(methods[1].active)
    }

    @Test
    fun `create envia POST con nombre y code opcional y agrega el metodo observado`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = paymentMethodJson(id = 8, code = "alias_sipap", name = "Alias SIPAP", isStandard = false),
            ),
        )

        val result = repository.create(name = " Alias SIPAP ", code = null)
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/payment-methods", request.target)
        assertTrue(request.bodyText().contains("\"name\":\"Alias SIPAP\""))
        assertTrue(request.bodyText().contains("\"active\":true"))
        assertFalse(request.bodyText().contains("\"code\""))
        assertEquals("alias_sipap", result.getOrThrow().code)
        assertEquals(listOf(8), repository.observe().first().map { it.id })
    }

    @Test
    fun `update activa o desactiva con PATCH minimal y reemplaza el metodo observado`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = paymentMethodJson(id = 8, code = "alias_sipap", name = "Alias SIPAP", isStandard = false),
            ),
        )
        assertTrue(repository.create("Alias SIPAP", "alias_sipap").isSuccess)
        server.takeRequest()

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = paymentMethodJson(
                    id = 8,
                    code = "alias_sipap",
                    name = "Alias SIPAP",
                    isStandard = false,
                    active = false,
                ),
            ),
        )

        val result = repository.update(id = 8, active = false)
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/realm/payment-methods/8", request.target)
        assertEquals("""{"active":false}""", request.bodyText())
        assertFalse(repository.observe().first().single().active)
    }

    @Test
    fun `delete envia DELETE y quita el metodo observado`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + paymentMethodJson(id = 8, code = "alias_sipap", name = "Alias SIPAP", isStandard = false) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        server.takeRequest()
        server.enqueue(MockResponse(code = 204, body = ""))

        val result = repository.delete(8)
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/realm/payment-methods/8", request.target)
        assertTrue(repository.observe().first().isEmpty())
    }

    @Test
    fun `cambio de sesion limpia el cache y un refresh fallido no muestra metodos ajenos`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + paymentMethodJson(id = 1, code = "transfer", name = "Transferencia", isStandard = true) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        assertEquals(listOf("transfer"), repository.observe().first().map { it.code })

        tokens.beginSession(access = "token-a", refresh = "refresh-a")
        assertEquals(emptyList<String>(), repository.observe().first().map { it.code })

        server.enqueue(
            MockResponse(
                code = 500,
                headers = jsonHeaders(),
                body = """{"detail":"error"}""",
            ),
        )
        assertTrue(repository.refresh().isFailure)
        assertTrue(repository.observe().first().isEmpty())
    }
}
