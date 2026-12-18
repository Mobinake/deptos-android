package com.deptos.android.data.repository

import com.deptos.android.core.network.SessionTokens
import com.deptos.android.domain.model.ReceiptSeriesDraft
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.receiptSeriesJson
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReceiptSeriesRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var tokens: SessionTokens
    private lateinit var repository: DefaultReceiptSeriesRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokens = SessionTokens()
        repository = DefaultReceiptSeriesRepository(deptosApi(server.url("/")), tokens)
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `refresh parsea series de recibos con todos los campos`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" +
                    receiptSeriesJson(
                        id = 3,
                        name = "Recibos 2026",
                        prefix = "R",
                        initialNumber = 100,
                        currentNumber = 104,
                        nextNumber = 105,
                        timbrado = "80012345",
                        validFrom = "2026-01-01",
                        validUntil = "2026-12-31",
                        active = true,
                    ) +
                    "," +
                    receiptSeriesJson(
                        id = 4,
                        name = null,
                        prefix = "NR",
                        initialNumber = 1,
                        currentNumber = null,
                        nextNumber = 1,
                        timbrado = null,
                        validFrom = null,
                        validUntil = null,
                        active = false,
                    ) +
                    "]",
            ),
        )

        val result = repository.refresh()
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/realm/receipt-series", request.target)

        val series = repository.observe().first()
        assertEquals(2, series.size)
        val first = series.first { it.id == 3 }
        assertEquals("Recibos 2026", first.name)
        assertEquals("R", first.prefix)
        assertEquals(100, first.initialNumber)
        assertEquals(104, first.currentNumber)
        assertEquals(105, first.nextNumber)
        assertEquals("80012345", first.timbrado)
        assertEquals("2026-01-01", first.validFrom)
        assertEquals("2026-12-31", first.validUntil)
        assertTrue(first.active)
        val second = series.first { it.id == 4 }
        assertNull(second.name)
        assertNull(second.currentNumber)
        assertNull(second.timbrado)
        assertNull(second.validFrom)
        assertFalse(second.active)
    }

    @Test
    fun `create envia POST con prefijo numero inicial timbrado vigencia y active`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = receiptSeriesJson(id = 9, name = "Recibos 2027", prefix = "A", initialNumber = 50),
            ),
        )

        val result = repository.create(
            ReceiptSeriesDraft(
                name = "Recibos 2027",
                prefix = "A",
                initialNumber = 50,
                timbrado = "999",
                validFrom = "2027-01-01",
                validUntil = "2027-12-31",
                active = true,
            ),
        )
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/receipt-series", request.target)
        val body = request.bodyText()
        assertTrue(body.contains("\"name\":\"Recibos 2027\""))
        assertTrue(body.contains("\"prefix\":\"A\""))
        assertTrue(body.contains("\"initial_number\":50"))
        assertTrue(body.contains("\"timbrado\":\"999\""))
        assertTrue(body.contains("\"valid_from\":\"2027-01-01\""))
        assertTrue(body.contains("\"valid_until\":\"2027-12-31\""))
        assertTrue(body.contains("\"active\":true"))
        assertEquals(9, result.getOrThrow().id)
    }

    @Test
    fun `setActive envia PATCH con solo active y actualiza la serie observada`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + receiptSeriesJson(id = 3, active = true) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        server.takeRequest()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = receiptSeriesJson(id = 3, active = false),
            ),
        )

        val result = repository.setActive(3, false)
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/realm/receipt-series/3", request.target)
        assertEquals("""{"active":false}""", request.bodyText())
        assertFalse(repository.observe().first().single().active)
    }

    @Test
    fun `delete envia DELETE y quita la serie observada`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + receiptSeriesJson(id = 3) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        server.takeRequest()
        server.enqueue(MockResponse(code = 204, body = ""))

        val result = repository.delete(3)
        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/realm/receipt-series/3", request.target)
        assertTrue(repository.observe().first().isEmpty())
    }

    @Test
    fun `refresh conserva una serie inactiva creada localmente`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = receiptSeriesJson(id = 9, prefix = "N", active = false),
            ),
        )
        val created = repository.create(
            ReceiptSeriesDraft(prefix = "N", initialNumber = 1, active = false),
        ).getOrThrow()
        assertFalse(created.active)
        server.takeRequest()

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + receiptSeriesJson(id = 3, prefix = "R", active = true) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)

        val series = repository.observe().first()
        assertEquals(listOf(3, 9), series.map { it.id })
        assertFalse(series.first { it.id == 9 }.active)
    }

    @Test
    fun `cambio de sesion limpia el cache y un refresh fallido no muestra series ajenas`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + receiptSeriesJson(id = 3, prefix = "R", active = true) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        assertEquals(listOf(3), repository.observe().first().map { it.id })

        tokens.beginSession(access = "token-a", refresh = "refresh-a")
        assertTrue(repository.observe().first().isEmpty())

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

    @Test
    fun `colector activo deja de ver series de la sesion anterior al cambiar de sesion`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" + receiptSeriesJson(id = 3, prefix = "R", active = true) + "]",
            ),
        )
        assertTrue(repository.refresh().isSuccess)
        server.takeRequest()

        val seen = mutableListOf<List<Int>>()
        val job = launch(Dispatchers.Unconfined) {
            repository.observe().collect { series -> seen += series.map { it.id } }
        }
        assertEquals(listOf(3), seen.last())

        tokens.beginSession(access = "token-b", refresh = "refresh-b")

        assertEquals(emptyList<Int>(), seen.last())
        job.cancel()
    }

    @Test
    fun `respuesta tardia de la sesion anterior no puebla el cache de la nueva sesion`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                entered.countDown()
                if (!release.await(5, TimeUnit.SECONDS)) throw AssertionError("No se liberó la respuesta")
                return MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = "[" + receiptSeriesJson(id = 3, prefix = "R", active = true) + "]",
                )
            }
        }
        tokens.beginSession(access = "token-a", refresh = "refresh-a")
        val pending = async(Dispatchers.IO) { repository.refresh() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        try {
            tokens.beginSession(access = "token-b", refresh = "refresh-b")
            release.countDown()
            assertTrue(pending.await().isSuccess)
        } finally {
            release.countDown()
        }

        assertTrue(repository.observe().first().isEmpty())
    }
}
