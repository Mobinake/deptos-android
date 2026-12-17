package com.deptos.android.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.export.CsvExportFiles
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import java.io.File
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var repository: DefaultExportRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, CsvExportFiles.EXPORTS_DIR).deleteRecursively()
        repository = DefaultExportRepository(context = context, api = deptosApi(server.url("/")))
    }

    @After
    fun tearDown() {
        File(context.filesDir, CsvExportFiles.EXPORTS_DIR).deleteRecursively()
        runCatching { server.close() }
    }

    private fun csvHeaders(report: CsvReport, year: Int) = Headers.headersOf(
        "Content-Type",
        "text/csv; charset=utf-8",
        "Content-Disposition",
        "attachment; filename=\"${report.wire}-$year.csv\"",
    )

    private fun exportsDir(): File = File(context.filesDir, CsvExportFiles.EXPORTS_DIR)

    @Test
    fun `descarga accounting csv y lo guarda en filesDir exports`() = runBlocking {
        val csv = "month,income,expenses,deposits,balance\r\n1,1500000.00,0.00,0.00,1500000.00\r\n"
        server.enqueue(
            MockResponse(
                code = 200,
                headers = csvHeaders(CsvReport.ACCOUNTING, 2026),
                body = csv,
            ),
        )

        val result = repository.downloadCsv(CsvReport.ACCOUNTING, 2026)

        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        val expected = File(exportsDir(), "accounting-2026.csv")
        assertEquals(expected.absolutePath, file.absolutePath)
        assertEquals(csv, file.readText())
        assertEquals(csv.toByteArray().size.toLong(), file.length())
        assertFalse(File(exportsDir(), "accounting-2026.csv.tmp").exists())

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/csv/accounting/2026", request.target)
    }

    @Test
    fun `cada reporte usa su slug del contrato y su nombre de archivo`() = runBlocking {
        val year = 2025
        val expectedTargets = listOf(
            CsvReport.TENANTS_INCOMING to "/api/v1/csv/tenants-incoming/2025",
            CsvReport.TENANTS_OUTGOING to "/api/v1/csv/tenants-outgoing/2025",
            CsvReport.SETTLEMENTS to "/api/v1/csv/settlements/2025",
            CsvReport.ACCOUNTING to "/api/v1/csv/accounting/2025",
        )

        expectedTargets.forEach { (report, target) ->
            val csv = "${report.wire}\r\n"
            server.enqueue(MockResponse(code = 200, headers = csvHeaders(report, year), body = csv))

            val file = repository.downloadCsv(report, year).getOrThrow()

            assertEquals(File(exportsDir(), "${report.wire}-2025.csv"), file)
            assertEquals(csv, file.readText())
            assertEquals(target, server.takeRequest().target)
        }
        assertEquals(4, exportsDir().listFiles()?.size)
    }

    @Test
    fun `un error 400 del servidor no deja archivo descargado`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 400,
                headers = jsonHeaders(),
                body = errorJson("INVALID_CSV_REPORT", "Reporte inexistente"),
            ),
        )

        val result = repository.downloadCsv(CsvReport.ACCOUNTING, 2026)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.BadRequest)
        assertEquals("Reporte inexistente", (failure as ApiFailure.BadRequest).detail)
        assertFalse(File(exportsDir(), "accounting-2026.csv").exists())
        assertFalse(File(exportsDir(), "accounting-2026.csv.tmp").exists())
    }

    @Test
    fun `sin red la descarga devuelve ApiFailure Network`() = runBlocking {
        runCatching { server.close() }

        val result = repository.downloadCsv(CsvReport.SETTLEMENTS, 2026)

        assertTrue(result.exceptionOrNull() is ApiFailure.Network)
        assertFalse(File(exportsDir(), "settlements-2026.csv").exists())
    }

    @Test
    fun `volver a exportar reemplaza el archivo anterior`() = runBlocking {
        val first = "month,income\r\n1,100.00\r\n"
        val second = "month,income\r\n1,200.00\r\n2,300.00\r\n"
        server.enqueue(MockResponse(code = 200, headers = csvHeaders(CsvReport.ACCOUNTING, 2026), body = first))
        server.enqueue(MockResponse(code = 200, headers = csvHeaders(CsvReport.ACCOUNTING, 2026), body = second))

        val firstFile = repository.downloadCsv(CsvReport.ACCOUNTING, 2026).getOrThrow()
        server.takeRequest()
        assertEquals(first, firstFile.readText())

        val secondFile = repository.downloadCsv(CsvReport.ACCOUNTING, 2026).getOrThrow()
        server.takeRequest()

        assertEquals(second, secondFile.readText())
        val files = exportsDir().listFiles().orEmpty().map { it.name }
        assertEquals(listOf("accounting-2026.csv"), files)
    }

    @Test
    fun `si no puede escribir el destino devuelve error y limpia el temporal`() = runBlocking {
        val dir = CsvExportFiles.exportsDir(context)
        server.enqueue(MockResponse(code = 200, headers = csvHeaders(CsvReport.ACCOUNTING, 2026), body = "month,income\r\n"))
        assertTrue(dir.setWritable(false))
        try {
            val result = repository.downloadCsv(CsvReport.ACCOUNTING, 2026)

            val failure = result.exceptionOrNull()
            assertTrue(failure is ApiFailure.Server)
            assertTrue((failure as ApiFailure.Server).detail.orEmpty().contains("CSV"))
            assertFalse(File(dir, "accounting-2026.csv.tmp").exists())
            assertFalse(File(dir, "accounting-2026.csv").exists())
        } finally {
            dir.setWritable(true)
        }
    }
}
