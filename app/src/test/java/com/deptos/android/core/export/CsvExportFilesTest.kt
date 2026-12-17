package com.deptos.android.core.export

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.testing.resetFileProviderCache
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CsvExportFilesTest {
    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `el manifest declara el FileProvider con la autoridad applicationId fileprovider`() {
        val context = context()
        val expectedAuthority = "${context.packageName}.fileprovider"
        assertEquals(expectedAuthority, CsvExportFiles.authority(context))

        val info = context.packageManager.resolveContentProvider(
            expectedAuthority,
            PackageManager.GET_META_DATA,
        )
        assertNotNull(info)
        assertEquals(FileProvider::class.java.name, info?.name)
        assertFalse(info?.exported ?: true)
        assertTrue(info?.grantUriPermissions ?: false)
    }

    @Test
    fun `el archivo destino vive en filesDir exports con el nombre del contrato`() {
        val context = context()
        val file = CsvExportFiles.targetFile(context, CsvReport.ACCOUNTING, 2026)

        assertEquals(File(context.filesDir, "exports"), file.parentFile)
        assertEquals("accounting-2026.csv", file.name)
        assertEquals("tenants-incoming-2025.csv", CsvExportFiles.fileName(CsvReport.TENANTS_INCOMING, 2025))
        assertEquals("tenants-outgoing-2025.csv", CsvExportFiles.fileName(CsvReport.TENANTS_OUTGOING, 2025))
        assertEquals("settlements-2025.csv", CsvExportFiles.fileName(CsvReport.SETTLEMENTS, 2025))
    }

    // FileProvider cachea su PathStrategy por autoridad en un mapa estático: todas las
    // aserciones que lo usan (contentUri, shareIntent y share) van en el mismo test para
    // compartir el mismo filesDir de Robolectric.
    @Test
    fun `contentUri shareIntent y share exponen el csv como content uri del fileprovider`() {
        resetFileProviderCache()
        val context = context()
        val file = CsvExportFiles.targetFile(context, CsvReport.ACCOUNTING, 2026)
        file.writeText("month,income\r\n1,100.00\r\n")

        val uri = CsvExportFiles.contentUri(context, file)

        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        assertTrue(uri.toString().contains("exports"))
        assertTrue(uri.toString().endsWith("accounting-2026.csv"))

        val chooser = CsvExportFiles.shareIntent(context, file)

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(send)
        assertEquals(Intent.ACTION_SEND, send?.action)
        assertEquals("text/csv", send?.type)
        assertTrue(send!!.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val stream = IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals("content", stream?.scheme)
        assertEquals("${context.packageName}.fileprovider", stream?.authority)
        assertTrue(stream.toString().endsWith("accounting-2026.csv"))
        assertEquals(uri, stream)

        val application = context as Application
        assertTrue(CsvExportFiles.share(application, file))

        val started = shadowOf(application).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val chooserSend = IntentCompat.getParcelableExtra(started, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(chooserSend)
        assertEquals(Intent.ACTION_SEND, chooserSend?.action)
        val chooserStream = IntentCompat.getParcelableExtra(chooserSend!!, Intent.EXTRA_STREAM, Uri::class.java)
        assertEquals(uri, chooserStream)

        val outside = File(context.filesDir, "fuera-de-exports.csv")
        outside.writeText("x")
        try {
            CsvExportFiles.contentUri(context, outside)
            fail("El FileProvider no debe exponer archivos fuera de exports/")
        } catch (_: IllegalArgumentException) {
            // esperado: FileProvider lanza IllegalArgumentException
        }
    }
}
