package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailSendRequest
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.testJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmailRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultEmailRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultEmailRepository(
            api = deptosApi(server.url("/")),
            dao = database.emailLogDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun emailJson(
        id: Int = 1,
        tenantId: Int? = 21,
        status: String = "sent",
        error: String? = null,
        kind: String = "rent_notice",
    ): String {
        val tenantJson = tenantId?.toString() ?: "null"
        val errorJson = if (error == null) "null" else "\"$error\""
        val sentAt = if (status == "sent") "\"2026-12-17T10:00:00Z\"" else "null"
        return """{"id":$id,"realm_id":10,"tenant_id":$tenantJson,"template_id":null,"document_id":null,""" +
            """"to_email":"ana@deptos.test","subject":"Aviso","body":"Hola","kind":"$kind","status":"$status",""" +
            """"error":$errorJson,"sent_at":$sentAt,"created_at":"2026-12-17T10:00:00Z"}"""
    }

    @Test
    fun `refresh descarga el historial de correos y filtra por inquilino`() = runBlocking {
        val body = """{"items":[${emailJson(id = 1, tenantId = 21)},${emailJson(id = 2, tenantId = 22)}],"total":2,"limit":200,"offset":0}"""
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = body))

        assertTrue(repository.refresh(tenantId = 21).isSuccess)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/emails?limit=200&offset=0&tenant_id=21", request.target)
        assertEquals(2, repository.observeEmails(null).first().size)
        assertEquals(listOf(1), repository.observeEmails(21).first().map { it.id })
    }

    @Test
    fun `send envia todos los campos del contrato y cachea el log enviado`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = emailJson(id = 9, kind = "receipt")))

        val result = repository.send(
            EmailSendRequest(
                tenantId = 21,
                toEmail = " ana@deptos.test ",
                subject = " Recibo ",
                body = "Adjunto recibo",
                templateId = 3,
                documentId = 4,
                kind = EmailKind.RECEIPT,
            ),
        )

        assertTrue(result.isSuccess)
        assertEquals(EmailStatus.SENT, result.getOrThrow().status)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/emails/send", request.target)
        val body = testJson.parseToJsonElement(request.bodyText()).jsonObject
        assertEquals("21", body["tenant_id"]?.jsonPrimitive?.content)
        assertEquals("ana@deptos.test", body["to_email"]?.jsonPrimitive?.content)
        assertEquals("Recibo", body["subject"]?.jsonPrimitive?.content)
        assertEquals("Adjunto recibo", body["body"]?.jsonPrimitive?.content)
        assertEquals("3", body["template_id"]?.jsonPrimitive?.content)
        assertEquals("4", body["document_id"]?.jsonPrimitive?.content)
        assertEquals("receipt", body["kind"]?.jsonPrimitive?.content)
        assertEquals(1, repository.observeEmails(21).first().size)
    }

    @Test
    fun `send con estado failed devuelve error pero conserva el log`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = emailJson(id = 10, status = "failed", error = "SMTP rechazó el envío"),
            ),
        )

        val result = repository.send(
            EmailSendRequest(toEmail = "ana@deptos.test", subject = "Aviso", body = "Hola"),
        )

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Server)
        assertEquals("SMTP rechazó el envío", (failure as ApiFailure.Server).detail)
        val cached = repository.observeEmails(null).first().single()
        assertEquals(EmailStatus.FAILED, cached.status)
        assertEquals("SMTP rechazó el envío", cached.error)
    }

    @Test
    fun `send sin SMTP configurado mapea BadRequest con el mensaje del servidor`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 400,
                headers = jsonHeaders(),
                body = errorJson("SMTP_NOT_CONFIGURED", "SMTP no configurado."),
            ),
        )

        val result = repository.send(
            EmailSendRequest(toEmail = "ana@deptos.test", subject = "Aviso", body = "Hola"),
        )

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.BadRequest)
        assertEquals("SMTP no configurado.", (failure as ApiFailure.BadRequest).detail)
    }

    @Test
    fun `testSmtp hace post a realm test smtp con destinatario opcional`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = """{"status":"sent"}"""))

        assertTrue(repository.testSmtp("prueba@deptos.test").isSuccess)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/test-smtp", request.target)
        val body = testJson.parseToJsonElement(request.bodyText()).jsonObject
        assertEquals("prueba@deptos.test", body["to_email"]?.jsonPrimitive?.content)
    }

    @Test
    fun `testSmtp propaga el error de configuracion`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 400,
                headers = jsonHeaders(),
                body = errorJson("SMTP_SEND_FAILED", "No se pudo enviar el correo de prueba."),
            ),
        )

        val result = repository.testSmtp(null)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.BadRequest)
        assertEquals("No se pudo enviar el correo de prueba.", (failure as ApiFailure.BadRequest).detail)
        val request = server.takeRequest()
        val body = testJson.parseToJsonElement(request.bodyText()).jsonObject
        assertNull(body["to_email"])
    }
}
