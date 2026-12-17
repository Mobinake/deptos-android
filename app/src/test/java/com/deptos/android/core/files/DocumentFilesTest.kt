package com.deptos.android.core.files

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import java.io.File
import com.deptos.android.testing.resetFileProviderCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentFilesTest {
    private lateinit var application: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        resetFileProviderCache()
        application = ApplicationProvider.getApplicationContext()
        context = application
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
    }

    @After
    fun tearDown() {
        File(context.filesDir, DocumentFiles.DOCUMENTS_DIR).deleteRecursively()
    }

    @Test
    fun `normaliza nombres seguros y valida extensiones permitidas`() {
        assertEquals("passwd", DocumentFiles.safeFileName("../../etc/passwd"))
        assertEquals("mi_contrato_1.pdf", DocumentFiles.safeFileName("mi contrato (1).pdf"))
        assertEquals("documento", DocumentFiles.safeFileName("   "))
        assertEquals("pdf", DocumentFiles.extensionOf("Contrato.PDF"))
        assertEquals("", DocumentFiles.extensionOf("sin-extension"))
        assertTrue(DocumentFiles.isAllowedExtension("pdf"))
        assertTrue(DocumentFiles.isAllowedExtension("jpeg"))
        assertTrue(DocumentFiles.isAllowedExtension("docx"))
        assertTrue(DocumentFiles.isAllowedExtension("xlsx"))
        assertFalse(DocumentFiles.isAllowedExtension("exe"))
        assertEquals("application/pdf", DocumentFiles.mimeTypeFor("a.pdf"))
        assertEquals("application/octet-stream", DocumentFiles.mimeTypeFor("a.bin"))
        assertEquals("documents", DocumentFiles.DOCUMENTS_DIR)
    }

    @Test
    fun `copia el uri a filesDir documents de forma atomica y rechaza tipos no permitidos`() {
        val source = File(context.cacheDir, "foto origen.png")
        source.writeText("bytes-de-imagen")
        val uri = Uri.fromFile(source)

        val copied = DocumentFiles.copyUriToDocuments(context, uri, "foto origen.png")

        assertEquals(File(context.filesDir, "documents"), copied.parentFile)
        assertEquals("foto_origen.png", copied.name)
        assertEquals("bytes-de-imagen", copied.readText())
        assertFalse(File(copied.parentFile, "foto_origen.png.tmp").exists())

        val invalid = File(context.cacheDir, "script.sh")
        invalid.writeText("#!/bin/sh")
        try {
            DocumentFiles.copyUriToDocuments(context, Uri.fromFile(invalid), "script.sh")
            fail("Debe rechazar extensiones no permitidas")
        } catch (_: IllegalArgumentException) {
            // esperado
        }
        assertFalse(File(context.filesDir, "documents/script.sh").exists())
    }

    // FileProvider cachea su PathStrategy por autoridad: todas las aserciones de URI van juntas.
    @Test
    fun `expone documentos como content uri del fileprovider para abrir y compartir`() {
        val source = File(context.cacheDir, "contrato.pdf")
        source.writeText("pdf-bytes")
        val file = DocumentFiles.copyUriToDocuments(context, Uri.fromFile(source), "contrato.pdf")

        val uri = DocumentFiles.contentUri(context, file)
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        assertTrue(uri.toString().contains("documents"))
        assertTrue(uri.toString().endsWith("contrato.pdf"))

        val open = DocumentFiles.openIntent(context, file, "application/pdf")
        assertEquals(Intent.ACTION_VIEW, open.action)
        assertEquals("application/pdf", open.type)
        assertTrue(open.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(uri, open.data)

        val chooser = DocumentFiles.shareIntent(context, file, "application/pdf")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(send)
        assertEquals(Intent.ACTION_SEND, send?.action)
        assertEquals(uri, IntentCompat.getParcelableExtra(send!!, Intent.EXTRA_STREAM, Uri::class.java))

        assertTrue(DocumentFiles.share(application, file, "application/pdf"))
        val started = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
