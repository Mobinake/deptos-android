package com.deptos.android.data.repository

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.whatsappReminderItemJson
import com.deptos.android.testing.whatsappRemindersJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: DefaultReminderRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = DefaultReminderRepository(api = deptosApi(server.url("/")))
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `parsea el contrato completo y envia los umbrales en la query`() = runBlocking {
        val rentsJson = """{"term":3,"period_start":"2026-10-01","due_date":"2026-10-10","days_overdue":69,"amount":"500000.00","status":"unpaid"}"""
        val documentsJson =
            """{"document_id":5,"name":"Contrato firmado","expiry_date":"2026-12-01","days_until_expiry":-17,"expired":true}"""
        val body = whatsappRemindersJson(
            unpaidDays = 5,
            contractDays = 15,
            documentDays = 20,
            itemsJson = whatsappReminderItemJson(
                unpaidRentsJson = rentsJson,
                documentsJson = documentsJson,
            ),
        )
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = body))

        val result = repository.fetch(ReminderThresholds(unpaidDays = 5, contractDays = 15, documentDays = 20))

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(
            "/api/v1/reminders/whatsapp?unpaid_days=5&contract_days=15&document_days=20",
            request.target,
        )
        val reminder = result.getOrThrow()
        assertEquals(ReminderThresholds(5, 15, 20), reminder.thresholds)
        assertEquals("2026-12-18T14:00:00Z", reminder.generatedAt)
        val item = reminder.items.single()
        assertEquals(1, item.tenantId)
        assertEquals("Ana Pérez", item.tenantName)
        assertEquals("/api/v1/tenants/1", item.tenantUrl)
        assertEquals("+595981123456", item.phone)
        assertTrue(item.phoneValid)
        assertEquals("https://wa.me/595981123456?text=Hola%20Ana", item.waUrl)
        assertTrue(item.canOpenWhatsapp)
        assertEquals("https://wa.me/595981123456?text=Hola%20Ana", item.whatsappUrl)
        assertFalse(item.needsContactUpdate)
        assertEquals("1500000.00", item.totalDebt)
        val rent = item.unpaidRents.single()
        assertEquals(3L, rent.term)
        assertEquals("2026-10-01", rent.periodStart)
        assertEquals("2026-10-10", rent.dueDate)
        assertEquals(69, rent.daysOverdue)
        assertEquals("500000.00", rent.amount)
        assertEquals(ReminderRentStatus.UNPAID, rent.status)
        assertEquals("2027-01-15", item.contract?.endDate)
        assertEquals(28, item.contract?.daysRemaining)
        val document = item.documents.single()
        assertEquals(5, document.documentId)
        assertEquals("Contrato firmado", document.name)
        assertEquals("2026-12-01", document.expiryDate)
        assertEquals(-17, document.daysUntilExpiry)
        assertTrue(document.expired)
        assertEquals("Hola Ana, tenés pendientes de pago.", item.message)
    }

    @Test
    fun `acepta contrato nulo documentos vacios y telefono invalido`() = runBlocking {
        val body = whatsappRemindersJson(
            itemsJson = whatsappReminderItemJson(
                tenantId = 7,
                phone = null,
                phoneValid = false,
                waUrl = null,
                contractJson = null,
            ),
        )
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = body))

        val result = repository.fetch(ReminderThresholds())

        val item = result.getOrThrow().items.single()
        assertNull(item.contract)
        assertTrue(item.documents.isEmpty())
        assertTrue(item.unpaidRents.isEmpty())
        assertNull(item.phone)
        assertFalse(item.phoneValid)
        assertNull(item.waUrl)
        assertFalse(item.canOpenWhatsapp)
        assertNull(item.whatsappUrl)
        assertTrue(item.needsContactUpdate)
    }

    @Test
    fun `mapea la respuesta de error del servidor a ApiFailure`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 403,
                headers = jsonHeaders(),
                body = errorJson("FORBIDDEN", "Sin permiso para ver recordatorios."),
            ),
        )

        val result = repository.fetch(ReminderThresholds())

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Forbidden)
        assertNotNull(failure)
    }

    @Test
    fun `parsea el estado partially_paid de un alquiler`() = runBlocking {
        val rentsJson = """{"term":4,"period_start":"2026-11-01","due_date":"2026-11-10","days_overdue":10,"amount":"250000.00","status":"partially_paid"}"""
        val body = whatsappRemindersJson(
            itemsJson = whatsappReminderItemJson(unpaidRentsJson = rentsJson),
        )
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = body))

        val rent = repository.fetch(ReminderThresholds()).getOrThrow().items.single().unpaidRents.single()

        assertEquals(ReminderRentStatus.PARTIALLY_PAID, rent.status)
        assertEquals(4L, rent.term)
    }
}
