package com.deptos.android.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.files.DocumentFiles
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentDraft
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.documentJson
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import java.io.File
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
class DocumentRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultDocumentRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultDocumentRepository(
            context = context,
            api = deptosApi(server.url("/")),
            dao = database.documentDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
        runCatching { server.close() }
    }

    private fun pageJson(items: String, total: Int = 1): String =
        """{"items":[$items],"total":$total,"limit":200,"offset":0}"""

    private fun documentsDir(): File = File(context.filesDir, DocumentFiles.DOCUMENTS_DIR)

    @Test
    fun `refresh pagina documentos y los cachea filtrando por inquilino`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = pageJson(
                    documentJson(id = 1, tenantId = 21, name = "Contrato", kind = "file", mimeType = "application/pdf") + "," +
                        documentJson(id = 2, tenantId = 22, name = "DNI", kind = "text", text = "123", mimeType = null, fileSize = null),
                ),
            ),
        )

        assertTrue(repository.refresh(tenantId = 21).isSuccess)

        val request = server.takeRequest()
        assertEquals("/api/v1/documents?limit=200&offset=0&tenant_id=21", request.target)
        assertEquals(2, repository.observeAll().first().size)
        val tenantDocs = repository.observeDocuments(tenantId = 21).first()
        assertEquals(listOf("Contrato"), tenantDocs.map { it.name })
    }

    @Test
    fun `createText envia multipart con campos del contrato y guarda el documento`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = documentJson(id = 5, tenantId = 21, name = "Nota", kind = "text", text = "Hola", mimeType = null, fileSize = null, expiryDate = "2027-01-01"),
            ),
        )

        val result = repository.createText(
            DocumentDraft(
                name = " Nota ",
                tenantId = 21,
                kind = DocumentKind.TEXT,
                text = "Hola",
                expiryDate = "2027-01-01",
            ),
        )

        assertTrue(result.exceptionOrNull().toString(), result.isSuccess)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/documents", request.target)
        assertTrue(request.headers["Content-Type"].orEmpty().startsWith("multipart/form-data"))
        val body = request.bodyText()
        assertTrue(body.contains("name=\"name\""))
        assertTrue(body.contains("Nota"))
        assertTrue(body.contains("name=\"kind\""))
        assertTrue(body.contains("text"))
        assertTrue(body.contains("name=\"tenant_id\""))
        assertTrue(body.contains("21"))
        assertTrue(body.contains("name=\"expiry_date\""))
        assertTrue(body.contains("2027-01-01"))
        assertFalse(body.contains("name=\"file\""))
        assertEquals("Nota", repository.observeAll().first().single().name)
    }

    @Test
    fun `uploadFile copia el archivo a filesDir documents y lo sube multipart`() = runBlocking {
        val source = File(context.cacheDir, "contrato.pdf")
        source.writeText("contenido-pdf")
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = documentJson(id = 8, tenantId = 21, name = "contrato.pdf", kind = "file", mimeType = "application/pdf", fileSize = 13),
            ),
        )

        val result = repository.uploadFile(
            uri = Uri.fromFile(source),
            name = "contrato.pdf",
            tenantId = 21,
            expiryDate = "2027-06-30",
        )

        assertTrue(result.exceptionOrNull().toString(), result.isSuccess)
        val local = File(documentsDir(), "contrato.pdf")
        assertTrue(local.isFile)
        assertEquals("contenido-pdf", local.readText())
        assertFalse(File(documentsDir(), "contrato.pdf.tmp").exists())

        val request = server.takeRequest()
        assertTrue(request.headers["Content-Type"].orEmpty().startsWith("multipart/form-data"))
        val body = request.bodyText()
        assertTrue(body.contains("name=\"kind\""))
        assertTrue(body.contains("file"))
        assertTrue(body.contains("name=\"name\""))
        assertTrue(body.contains("contrato.pdf"))
        assertTrue(body.contains("contenido-pdf"))
        assertTrue(body.contains("filename=\"contrato.pdf\""))
        assertEquals(DocumentKind.FILE, repository.observeAll().first().single().kind)
    }

    @Test
    fun `uploadFile rechaza extension no permitida sin llamar al servidor`() = runBlocking {
        val source = File(context.cacheDir, "malware.exe")
        source.writeBytes(byteArrayOf(1, 2, 3))

        val result = repository.uploadFile(uri = Uri.fromFile(source), name = "malware.exe")

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Validation)
        assertEquals(0, server.requestCount)
        assertTrue(documentsDir().listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `download escribe el archivo atomico en filesDir documents y respeta el nombre`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "bytes-del-pdf",
            ),
        )
        val document = Document(
            id = 4,
            realmId = 10,
            tenantId = 21,
            name = "Recibo enero",
            kind = DocumentKind.FILE,
            mimeType = "application/pdf",
        )

        val result = repository.download(document)

        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        assertEquals(File(documentsDir(), "Recibo_enero.pdf").absolutePath, file.absolutePath)
        assertEquals("bytes-del-pdf", file.readText())
        assertEquals(file.absolutePath, repository.localFile(document).absolutePath)
        assertFalse(File(documentsDir(), "Recibo_enero.pdf.tmp").exists())
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/documents/4/download", request.target)
    }

    @Test
    fun `download con error 404 no deja archivo descargado`() = runBlocking {
        server.enqueue(
            MockResponse(code = 404, headers = jsonHeaders(), body = errorJson("NOT_FOUND", "Documento no encontrado")),
        )
        val document = Document(
            id = 4,
            realmId = 10,
            name = "archivo.pdf",
            kind = DocumentKind.FILE,
            mimeType = "application/pdf",
        )

        val result = repository.download(document)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.NotFound)
        assertEquals("Documento no encontrado", (failure as ApiFailure.NotFound).detail)
        assertFalse(File(documentsDir(), "archivo.pdf").exists())
    }

    @Test
    fun `update y delete actualizan la cache local`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = documentJson(id = 4, name = "Renombrado", expiryDate = "2027-02-01"),
            ),
        )
        server.enqueue(MockResponse(code = 204))

        val updated = repository.update(id = 4, name = "Renombrado", expiryDate = "2027-02-01")
        assertTrue(updated.isSuccess)
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        assertEquals("/api/v1/documents/4", patch.target)
        val patchBody = patch.bodyText()
        assertTrue(patchBody.contains("\"name\":\"Renombrado\""))
        assertTrue(patchBody.contains("\"expiry_date\":\"2027-02-01\""))

        val deleted = repository.delete(4)
        assertTrue(deleted.isSuccess)
        assertEquals("DELETE", server.takeRequest().method)
        assertTrue(repository.observeAll().first().isEmpty())
    }
}
