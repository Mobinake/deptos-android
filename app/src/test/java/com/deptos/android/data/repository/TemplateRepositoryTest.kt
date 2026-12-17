package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.domain.model.TemplateDraft
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.templateJson
import com.deptos.android.testing.testJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.deptos.android.testing.bodyText

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TemplateRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultTemplateRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultTemplateRepository(
            api = deptosApi(server.url("/")),
            dao = database.templateDao(),
            json = testJson,
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun pageJson(items: String, total: Int = 1): String =
        """{"items":[$items],"total":$total,"limit":200,"offset":0}"""

    @Test
    fun `refresh descarga plantillas y las cachea en Room`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = pageJson(templateJson(id = 1, name = "Contrato") + "," + templateJson(id = 2, name = "Aviso", kind = "file_descriptor", text = null)),
            ),
        )

        val result = repository.refresh()

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/templates?limit=200&offset=0", request.target)
        val stored = repository.observeAll().first()
        assertEquals(listOf("Aviso", "Contrato"), stored.map { it.name })
        assertEquals(TemplateKind.FILE_DESCRIPTOR, stored.first { it.id == 2 }.kind)
    }

    @Test
    fun `create envia idempotency key y cuerpo snake case y guarda la respuesta`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = templateJson(id = 7, name = "Contrato nuevo", text = "Cláusula 1"),
            ),
        )

        val result = repository.create(
            TemplateDraft(name = " Contrato nuevo ", description = "Desc", kind = TemplateKind.TEXT, text = "Cláusula 1"),
        )

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/templates", request.target)
        assertFalse(request.headers["Idempotency-Key"].isNullOrBlank())
        val body = testJson.parseToJsonElement(request.bodyText()).jsonObject
        assertEquals("Contrato nuevo", body["name"]?.jsonPrimitive?.content)
        assertEquals("Desc", body["description"]?.jsonPrimitive?.content)
        assertEquals("text", body["kind"]?.jsonPrimitive?.content)
        assertEquals("Cláusula 1", body["text"]?.jsonPrimitive?.content)
        assertEquals("Contrato nuevo", repository.observeAll().first().single().name)
    }

    @Test
    fun `update hace patch de la plantilla y delete la quita del cache`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = templateJson(id = 3, name = "Editada", text = "Nuevo texto"),
            ),
        )
        server.enqueue(MockResponse(code = 204))

        val updated = repository.update(
            id = 3,
            draft = TemplateDraft(name = "Editada", kind = TemplateKind.TEXT, text = "Nuevo texto"),
        )

        assertTrue(updated.isSuccess)
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        assertEquals("/api/v1/templates/3", patch.target)
        val patchBody: JsonObject = testJson.parseToJsonElement(patch.bodyText()).jsonObject
        assertEquals("Editada", patchBody["name"]?.jsonPrimitive?.content)
        assertEquals("Nuevo texto", patchBody["text"]?.jsonPrimitive?.content)

        val deleted = repository.delete(3)
        assertTrue(deleted.isSuccess)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/templates/3", delete.target)
        assertTrue(repository.observeAll().first().isEmpty())
    }

    @Test
    fun `un error del servidor se mapea a ApiFailure con el mensaje`() = runBlocking {
        server.enqueue(
            MockResponse(code = 400, headers = jsonHeaders(), body = errorJson("VALIDATION_ERROR", "Nombre inválido")),
        )

        val result = repository.create(TemplateDraft(name = "x", kind = TemplateKind.TEXT, text = "y"))

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.BadRequest)
        assertEquals("Nombre inválido", (failure as ApiFailure.BadRequest).detail)
    }

    @Test
    fun `applyPull hace upsert y elimina los ids removidos`() = runBlocking {
        val dto = com.deptos.android.data.remote.dto.TemplateDto(
            id = 9,
            realmId = 10,
            name = "Desde sync",
            kind = "text",
            text = "Contenido",
        )
        repository.applyPull(listOf(dto), emptyList())
        assertEquals("Desde sync", repository.observeAll().first().single().name)

        repository.applyPull(emptyList(), listOf(9))
        assertTrue(repository.observeAll().first().isEmpty())
    }
}
