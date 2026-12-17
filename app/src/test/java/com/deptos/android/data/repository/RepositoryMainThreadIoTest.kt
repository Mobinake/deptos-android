package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.export.CsvExportFiles
import com.deptos.android.core.files.DocumentFiles
import com.deptos.android.core.pdf.PdfDocumentWriter
import com.deptos.android.core.pdf.PdfExportFiles
import com.deptos.android.core.pdf.PdfGenerator
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.sampleRentDetail
import com.deptos.android.testing.sampleTenant
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regresión issue #71: el body de una descarga debe leerse y escribirse a disco fuera del
 * hilo Main (viewModelScope), donde OkHttp lanza NetworkOnMainThreadException.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepositoryMainThreadIoTest {
    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private var database: DeptosDatabase? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, CsvExportFiles.EXPORTS_DIR).deleteRecursively()
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
        File(context.filesDir, PdfExportFiles.PDFS_DIR).deleteRecursively()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database?.close()
        File(context.filesDir, CsvExportFiles.EXPORTS_DIR).deleteRecursively()
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
        File(context.filesDir, PdfExportFiles.PDFS_DIR).deleteRecursively()
    }

    private fun recordingApi(onRead: (String) -> Unit, content: String, mediaType: String) =
        deptosApi(
            baseUrl = "https://deptos.test/".toHttpUrl(),
            client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(recordingBody(content, mediaType, onRead))
                        .build()
                }
                .build(),
        )

    private fun recordingBody(
        content: String,
        mediaType: String,
        onRead: (String) -> Unit,
    ): ResponseBody {
        val type = mediaType.toMediaType()
        val buffer = Buffer().writeUtf8(content)
        return object : ResponseBody() {
            override fun contentType(): MediaType? = type
            override fun contentLength(): Long = buffer.size
            override fun source(): BufferedSource = object : ForwardingSource(buffer) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    onRead(Thread.currentThread().name)
                    return super.read(sink, byteCount)
                }
            }.buffer()
        }
    }

    @Test
    fun `downloadCsv lee el body fuera del hilo Main`() = runTest(mainDispatcher) {
        var readThread: String? = null
        val api = recordingApi(
            onRead = { readThread = it },
            content = "month,income\r\n1,1500000.00\r\n",
            mediaType = "text/csv; charset=utf-8",
        )
        val repository = DefaultExportRepository(context = context, api = api)

        var mainThread = ""
        val result = withContext(Dispatchers.Main) {
            mainThread = Thread.currentThread().name
            repository.downloadCsv(CsvReport.ACCOUNTING, 2026)
        }

        assertTrue(result.exceptionOrNull().toString(), result.isSuccess)
        assertNotNull("El body debe haberse leído", readThread)
        assertNotEquals("El body se leyó en el hilo Main", mainThread, readThread)
        assertTrue(result.getOrThrow().isFile)
    }

    @Test
    fun `download de documento lee el body fuera del hilo Main`() = runTest(mainDispatcher) {
        var readThread: String? = null
        val api = recordingApi(
            onRead = { readThread = it },
            content = "bytes-del-pdf",
            mediaType = "application/pdf",
        )
        val db = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        database = db
        val repository = DefaultDocumentRepository(context = context, api = api, dao = db.documentDao())
        val document = Document(
            id = 4,
            realmId = 10,
            tenantId = 21,
            name = "Recibo enero",
            kind = DocumentKind.FILE,
            mimeType = "application/pdf",
        )

        var mainThread = ""
        val result = withContext(Dispatchers.Main) {
            mainThread = Thread.currentThread().name
            repository.download(document)
        }

        assertTrue(result.exceptionOrNull().toString(), result.isSuccess)
        assertNotNull("El body debe haberse leído", readThread)
        assertNotEquals("El body se leyó en el hilo Main", mainThread, readThread)
        assertTrue(result.getOrThrow().isFile)
    }

    @Test
    fun `generar PDF escribe a disco fuera del hilo Main`() = runTest(mainDispatcher) {
        var writeThread: String? = null
        val writer = object : PdfDocumentWriter {
            override fun write(output: OutputStream, blocks: List<com.deptos.android.core.pdf.PdfBlock>, pageWidth: Int, pageHeight: Int) {
                writeThread = Thread.currentThread().name
                output.write("%PDF-1.4\n".toByteArray())
            }
        }
        val generator = PdfGenerator(context = context, writer = writer)

        var mainThread = ""
        val result = withContext(Dispatchers.Main) {
            mainThread = Thread.currentThread().name
            generator.rentNotice(sampleOrganization(), sampleTenant(serverId = 21), sampleRentDetail())
        }

        assertTrue(result.exceptionOrNull().toString(), result.isSuccess)
        assertNotNull("El PDF debe haberse escrito", writeThread)
        assertNotEquals("El PDF se escribió en el hilo Main", mainThread, writeThread)
        assertTrue(result.getOrThrow().isFile)
    }
}
