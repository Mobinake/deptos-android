package com.deptos.android.core.pdf

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantContact
import com.deptos.android.domain.model.TenantProperty
import com.deptos.android.testing.resetFileProviderCache
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.sampleRentDetail
import com.deptos.android.testing.sampleTenant
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private class CapturingPdfWriter(
    private val fail: Boolean = false,
) : PdfDocumentWriter {
    var calls = 0
    var capturedBlocks: List<PdfBlock> = emptyList()
    var pageWidth = 0
    var pageHeight = 0

    override fun write(output: OutputStream, blocks: List<PdfBlock>, pageWidth: Int, pageHeight: Int) {
        calls += 1
        capturedBlocks = blocks
        this.pageWidth = pageWidth
        this.pageHeight = pageHeight
        if (fail) throw IllegalStateException("fallo de escritura")
        output.write("%PDF-1.4\n".toByteArray())
        output.write(blocks.joinToString("\n") { it.text }.toByteArray())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfGeneratorTest {
    private lateinit var application: Application
    private lateinit var context: Context
    private lateinit var writer: CapturingPdfWriter
    private lateinit var generator: PdfGenerator

    @Before
    fun setUp() {
        resetFileProviderCache()
        application = ApplicationProvider.getApplicationContext()
        context = application
        File(context.filesDir, PdfExportFiles.PDFS_DIR).deleteRecursively()
        writer = CapturingPdfWriter()
        generator = PdfGenerator(context, writer)
    }

    @After
    fun tearDown() {
        File(context.filesDir, PdfExportFiles.PDFS_DIR).deleteRecursively()
    }

    private fun rentDetail(): RentDetail = sampleRentDetail(
        tenantId = 21,
        tenantName = "Ana Pérez",
        payments = listOf(
            RentPayment(
                id = 1,
                date = "2026-12-03",
                amount = MoneyFormat.parse("500000.00"),
                paymentType = com.deptos.android.domain.model.PaymentType.TRANSFER,
                reference = "TRX-1",
            ),
        ),
    )

    private fun tenant(): Tenant = sampleTenant(
        localId = "t-21",
        serverId = 21,
        name = "Ana Pérez",
        endDate = "2026-12-31",
    ).copy(
        contacts = listOf(TenantContact(name = "Ana", email = "ana@deptos.test", phone1 = "0981123456")),
        properties = listOf(
            TenantProperty(propertyId = 5, rent = "1500000.00", entryDate = "2026-01-01"),
        ),
        deposits = listOf(
            com.deptos.android.domain.model.SecurityDeposit(
                kind = com.deptos.android.domain.model.SecurityDepositKind.ENTRY,
                amount = "1500000.00",
                date = "2026-01-05",
                paymentType = com.deptos.android.domain.model.PaymentType.TRANSFER,
            ),
        ),
    )

    @Test
    fun `genera aviso de renta en filesDir pdfs con contenido y datos del dominio`() = runBlocking {
        val organization = sampleOrganization(name = "Org Demo")
        val tenant = tenant()
        val rent = rentDetail()

        val result = generator.rentNotice(organization, tenant, rent)

        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        assertEquals(File(context.filesDir, "pdfs"), file.parentFile)
        assertEquals("aviso-renta-21-${rent.term}.pdf", file.name)
        assertTrue(file.isFile)
        val content = file.readText()
        assertTrue(content.startsWith("%PDF-1.4"))
        assertFalse(File(file.parentFile, "${file.name}.tmp").exists())

        val texts = writer.capturedBlocks.map { it.text }
        assertEquals(PdfKind.RENT_NOTICE.title, texts.first())
        assertTrue(texts.contains("Org Demo"))
        assertTrue(texts.any { it.contains("Ana Pérez") })
        assertTrue(texts.any { it.contains("INQUILINO", ignoreCase = true) || it.contains("Inquilino: Ana Pérez") })
        assertTrue(texts.any { it.contains("TOTAL DEL PERÍODO") })
        assertTrue(texts.any { it.contains(MoneyFormat.format(rent.total.grandTotal, organization.currencySymbol)) })
        assertTrue(texts.any { it.startsWith("Datos para transferencia") })
        assertEquals(PdfExportFiles.PAGE_WIDTH, writer.pageWidth)
        assertEquals(PdfExportFiles.PAGE_HEIGHT, writer.pageHeight)
    }

    @Test
    fun `genera recibo de pago con los pagos registrados`() = runBlocking {
        val organization = sampleOrganization()
        val tenant = tenant()
        val rent = rentDetail()

        val file = generator.paymentReceipt(organization, tenant, rent, rent.payments.single()).getOrThrow()

        assertEquals("recibo-pago-21-${rent.term}.pdf", file.name)
        val texts = writer.capturedBlocks.map { it.text }
        assertEquals(PdfKind.PAYMENT_RECEIPT.title, texts.first())
        assertTrue(texts.any { it.contains("2026-12-03") && it.contains("Transferencia") && it.contains("TRX-1") })
        assertTrue(texts.any { it.contains("Total pagado") })
    }

    @Test
    fun `genera resumen de contrato con contacto propiedades y deposito`() = runBlocking {
        val organization = sampleOrganization()
        val tenant = tenant()

        val file = generator.contractSummary(organization, tenant).getOrThrow()

        assertEquals("resumen-contrato-21.pdf", file.name)
        val texts = writer.capturedBlocks.map { it.text }
        assertEquals(PdfKind.CONTRACT_SUMMARY.title, texts.first())
        assertTrue(texts.any { it.contains("Vigencia: 2026-01-01 al 2026-12-31") || it.contains("2026-01-01") })
        assertTrue(texts.any { it.contains("ana@deptos.test") })
        assertTrue(texts.any { it.contains("Propiedad #5") })
        assertTrue(texts.any { it.contains("Depósitos") })
    }

    @Test
    fun `si el escritor falla devuelve error y limpia el temporal`() = runBlocking {
        val failing = PdfGenerator(context, CapturingPdfWriter(fail = true))

        val result = failing.rentNotice(sampleOrganization(), tenant(), rentDetail())

        assertTrue(result.isFailure)
        val dir = File(context.filesDir, "pdfs")
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    // FileProvider cachea su PathStrategy por autoridad: todas las aserciones de URI van juntas.
    @Test
    fun `expone el pdf con content uri del fileprovider y share chooser`() = runBlocking {
        val file = generator.rentNotice(sampleOrganization(), tenant(), rentDetail()).getOrThrow()

        val uri = PdfExportFiles.contentUri(context, file)
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        assertTrue(uri.toString().contains("pdfs"))
        assertTrue(uri.toString().endsWith(file.name))

        val chooser = PdfExportFiles.shareIntent(context, file)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(send)
        assertEquals(Intent.ACTION_SEND, send?.action)
        assertEquals("application/pdf", send?.type)
        val stream = IntentCompat.getParcelableExtra(send!!, Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(uri, stream)

        assertTrue(PdfExportFiles.share(application, file))
        val started = shadowOf(application).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun `incluye logo y pie institucional cuando estan configurados`() = runBlocking {
        val loader = FakeLogoLoader(bytes = "logo-bytes".toByteArray())
        generator.logoLoader = loader
        val organization = sampleOrganization().copy(
            logoUrl = "https://cdn.deptos.test/logo.png",
            documentFooter = "Pie institucional",
        )

        val file = generator.paymentReceipt(organization, tenant(), rentDetail()).getOrThrow()

        assertTrue(file.isFile)
        assertEquals("https://cdn.deptos.test/logo.png", loader.requested)
        val blocks = writer.capturedBlocks
        assertEquals("logo-bytes", blocks.first().image?.decodeToString())
        assertEquals("Pie institucional", blocks.last().text)
    }

    @Test
    fun `si el logo falla genera el pdf sin logo y conserva el pie`() = runBlocking {
        generator.logoLoader = FakeLogoLoader(error = IllegalStateException("logo inaccesible"))
        val organization = sampleOrganization().copy(
            logoUrl = "https://cdn.deptos.test/missing.png",
            documentFooter = "Pie institucional",
        )

        val result = generator.rentNotice(organization, tenant(), rentDetail())

        assertTrue(result.isSuccess)
        assertTrue(writer.capturedBlocks.none { it.image != null })
        assertTrue(writer.capturedBlocks.any { it.text == "Pie institucional" })
    }

    @Test
    fun `sin logo_url no intenta descargar logo`() = runBlocking {
        val loader = FakeLogoLoader(bytes = "logo-bytes".toByteArray())
        generator.logoLoader = loader

        generator.contractSummary(sampleOrganization(), tenant()).getOrThrow()

        assertNull(loader.requested)
        assertTrue(writer.capturedBlocks.none { it.image != null })
    }

    @Test
    fun `limites del logo reducen el bitmap al tamano de dibujo y descartan dimensiones inseguras`() {
        assertEquals(32, LogoBitmapLimits.sampleSize(4000, 3000, 523f, 96f))
        assertEquals(1, LogoBitmapLimits.sampleSize(120, 60, 523f, 96f))
        assertEquals(8, LogoBitmapLimits.sampleSize(800, 600, 110f, 96f))
        assertNull(LogoBitmapLimits.sampleSize(8000, 6000, 523f, 96f))
        assertNull(LogoBitmapLimits.sampleSize(5000, 100, 523f, 96f))
        assertNull(LogoBitmapLimits.sampleSize(0, 100, 523f, 96f))
        assertNull(LogoBitmapLimits.sampleSize(-10, -10, 523f, 96f))
    }

    @Test
    fun `tamano de dibujo sale de los bounds originales sin agrandar`() {
        val sampled = LogoBitmapLimits.drawSize(1000, 200, 523f, 96f)
        assertEquals(480f, sampled.width, 0.01f)
        assertEquals(96f, sampled.height, 0.01f)

        val small = LogoBitmapLimits.drawSize(120, 60, 523f, 96f)
        assertEquals(120f, small.width, 0.01f)
        assertEquals(60f, small.height, 0.01f)

        val large = LogoBitmapLimits.drawSize(4000, 3000, 523f, 96f)
        assertEquals(128f, large.width, 0.01f)
        assertEquals(96f, large.height, 0.01f)
    }
}

private class FakeLogoLoader(
    private val bytes: ByteArray? = null,
    private val error: Throwable? = null,
) : LogoLoader {
    var requested: String? = null

    override fun load(url: String): ByteArray? {
        requested = url
        error?.let { throw it }
        return bytes
    }
}
