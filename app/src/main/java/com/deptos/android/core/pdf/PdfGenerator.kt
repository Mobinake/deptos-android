package com.deptos.android.core.pdf

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.repository.PdfRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface PdfDocumentWriter {
    fun write(output: OutputStream, blocks: List<PdfBlock>, pageWidth: Int, pageHeight: Int)
}

class AndroidPdfDocumentWriter @Inject constructor() : PdfDocumentWriter {
    override fun write(output: OutputStream, blocks: List<PdfBlock>, pageWidth: Int, pageHeight: Int) {
        val document = PdfDocument()
        val margin = 36f
        val contentWidth = pageWidth - margin * 2
        val lineSpacing = 1.35f
        var pageNumber = 1
        var page = document.startPage(pageInfo(pageWidth, pageHeight, pageNumber))
        var canvas = page.canvas
        var y = margin

        fun startNewPage() {
            document.finishPage(page)
            pageNumber += 1
            page = document.startPage(pageInfo(pageWidth, pageHeight, pageNumber))
            canvas = page.canvas
            y = margin
        }

        blocks.forEach { block ->
            val imageBytes = block.image
            if (imageBytes != null) {
                val maxHeight = LOGO_MAX_HEIGHT
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
                val sampleSize = LogoBitmapLimits.sampleSize(bounds.outWidth, bounds.outHeight, contentWidth, maxHeight)
                if (sampleSize != null) {
                    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
                    if (bitmap != null) {
                        val drawSize = LogoBitmapLimits.drawSize(
                            bounds.outWidth,
                            bounds.outHeight,
                            contentWidth,
                            maxHeight,
                        )
                        val drawWidth = drawSize.width
                        val drawHeight = drawSize.height
                        if (y + drawHeight > pageHeight - margin) startNewPage()
                        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(
                            bitmap,
                            null,
                            RectF(margin, y, margin + drawWidth, y + drawHeight),
                            imagePaint,
                        )
                        y += drawHeight + 10f
                    }
                }
                return@forEach
            }
            val paint = paintFor(block.style)
            val lines = wrapText(block.text, paint, contentWidth)
            val lineHeight = paint.textSize * lineSpacing
            lines.forEach { line ->
                if (y + lineHeight > pageHeight - margin) startNewPage()
                canvas.drawText(line, margin, y + paint.textSize, paint)
                y += lineHeight
            }
            y += if (block.style == PdfStyle.TITLE) 14f else 6f
        }
        document.finishPage(page)
        document.writeTo(output)
        document.close()
    }

    private fun pageInfo(width: Int, height: Int, number: Int): PdfDocument.PageInfo =
        PdfDocument.PageInfo.Builder(width, height, number).create()

    private fun paintFor(style: PdfStyle): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = when (style) {
            PdfStyle.TITLE -> Color.BLACK
            PdfStyle.SUBTITLE -> Color.rgb(33, 33, 33)
            PdfStyle.BODY -> Color.rgb(40, 40, 40)
            PdfStyle.MUTED -> Color.rgb(110, 110, 110)
            PdfStyle.IMAGE -> Color.BLACK
        }
        textSize = when (style) {
            PdfStyle.TITLE -> 20f
            PdfStyle.SUBTITLE -> 13f
            PdfStyle.BODY -> 11f
            PdfStyle.MUTED -> 9.5f
            PdfStyle.IMAGE -> 11f
        }
        isFakeBoldText = style == PdfStyle.TITLE || style == PdfStyle.SUBTITLE
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isBlank()) return listOf("")
        val result = mutableListOf<String>()
        text.split('\n').forEach { paragraph ->
            if (paragraph.isBlank()) {
                result += ""
                return@forEach
            }
            var current = StringBuilder()
            paragraph.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                    result += current.toString()
                    current = StringBuilder(word)
                } else {
                    current = StringBuilder(candidate)
                }
                if (paint.measureText(current.toString()) > maxWidth) {
                    val pieces = breakLongWord(current.toString(), paint, maxWidth)
                    pieces.dropLast(1).forEach { result += it }
                    current = StringBuilder(pieces.last())
                }
            }
            if (current.isNotEmpty()) result += current.toString()
        }
        return result
    }

    private fun breakLongWord(word: String, paint: Paint, maxWidth: Float): List<String> {
        val pieces = mutableListOf<String>()
        var start = 0
        while (start < word.length) {
            val count = paint.breakText(word, start, word.length, true, maxWidth, null).coerceAtLeast(1)
            pieces += word.substring(start, start + count)
            start += count
        }
        return pieces.ifEmpty { listOf(word) }
    }
}

internal data class LogoDrawSize(val width: Float, val height: Float)

internal object LogoBitmapLimits {
    const val MAX_SOURCE_SIDE = 4096
    const val MAX_SOURCE_PIXELS = 16_000_000L

    fun drawSize(width: Int, height: Int, maxWidth: Float, maxHeight: Float): LogoDrawSize {
        val scale = minOf(maxWidth / width, maxHeight / height, 1f)
        return LogoDrawSize(width * scale, height * scale)
    }

    fun sampleSize(width: Int, height: Int, maxWidth: Float, maxHeight: Float): Int? {
        if (width <= 0 || height <= 0) return null
        if (width > MAX_SOURCE_SIDE || height > MAX_SOURCE_SIDE) return null
        if (width.toLong() * height.toLong() > MAX_SOURCE_PIXELS) return null
        val safeWidth = maxWidth.coerceAtLeast(1f)
        val safeHeight = maxHeight.coerceAtLeast(1f)
        var sample = 1
        while (width / sample > safeWidth || height / sample > safeHeight) sample *= 2
        return sample
    }
}

private const val LOGO_MAX_HEIGHT = 96f

interface LogoLoader {
    fun load(url: String): ByteArray?
}

class UrlLogoLoader : LogoLoader {
    override fun load(url: String): ByteArray? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        val connection = runCatching {
            uri.toURL().openConnection() as HttpURLConnection
        }.getOrNull() ?: return null
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { stream ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8_192)
                var total = 0
                while (true) {
                    val read = stream.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_LOGO_BYTES) return null
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (_: Throwable) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000
        const val MAX_LOGO_BYTES = 2_000_000
    }
}

/**
 * PDFs nativos en `filesDir/pdfs/` y compartidos como `content://` mediante el
 * FileProvider `${applicationId}.fileprovider` (ver `res/xml/file_paths.xml`).
 */
@Singleton
class PdfGenerator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val writer: PdfDocumentWriter,
) : PdfRepository {
    internal var logoLoader: LogoLoader = UrlLogoLoader()

    override suspend fun rentNotice(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
    ): Result<File> = generate(
        PdfKind.RENT_NOTICE,
        organization.logoUrl,
        { logo -> PdfContent.rentNotice(organization, tenant, rent, logo) },
    ) {
        "${PdfKind.RENT_NOTICE.slug}-${tenant.serverId ?: tenant.localId}-${rent.term}.pdf"
    }

    override suspend fun paymentReceipt(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
        payment: RentPayment?,
    ): Result<File> = generate(
        PdfKind.PAYMENT_RECEIPT,
        organization.logoUrl,
        { logo -> PdfContent.paymentReceipt(organization, tenant, rent, payment, logo) },
    ) {
        "${PdfKind.PAYMENT_RECEIPT.slug}-${tenant.serverId ?: tenant.localId}-${rent.term}.pdf"
    }

    override suspend fun contractSummary(
        organization: Organization,
        tenant: Tenant,
    ): Result<File> = generate(
        PdfKind.CONTRACT_SUMMARY,
        organization.logoUrl,
        { logo -> PdfContent.contractSummary(organization, tenant, logo) },
    ) {
        "${PdfKind.CONTRACT_SUMMARY.slug}-${tenant.serverId ?: tenant.localId}.pdf"
    }

    private suspend fun generate(
        kind: PdfKind,
        logoUrl: String?,
        blocks: (ByteArray?) -> List<PdfBlock>,
        name: () -> String,
    ): Result<File> =
        try {
            val target = withContext(Dispatchers.IO) {
                val renderedBlocks = blocks(loadLogo(logoUrl))
                val dir = pdfsDir(context)
                val fileName = safePdfName(name())
                val file = File(dir, fileName)
                val temp = File(dir, "$fileName${PdfExportFiles.TEMP_SUFFIX}")
                try {
                    temp.outputStream().use { output ->
                        writer.write(output, renderedBlocks, PdfExportFiles.PAGE_WIDTH, PdfExportFiles.PAGE_HEIGHT)
                    }
                    if (!temp.renameTo(file)) {
                        temp.copyTo(file, overwrite = true)
                        temp.delete()
                    }
                } catch (error: Throwable) {
                    temp.delete()
                    throw error
                }
                file
            }
            Result.success(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

    private fun loadLogo(url: String?): ByteArray? {
        val target = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            logoLoader.load(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun safePdfName(raw: String): String {
        val cleaned = raw.filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
            .trim('.')
        return cleaned.takeIf { it.endsWith(".pdf") } ?: "${cleaned.ifBlank { "documento" }}.pdf"
    }
}

object PdfExportFiles {
    const val PDFS_DIR = "pdfs"
    const val TEMP_SUFFIX = ".tmp"
    const val MIME_TYPE = "application/pdf"
    const val PAGE_WIDTH = 595
    const val PAGE_HEIGHT = 842

    fun pdfsDir(context: Context): File {
        val dir = File(context.filesDir, PDFS_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun contentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, authority(context), file)

    fun shareIntent(context: Context, file: File): Intent {
        val uri = contentUri(context, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun share(context: Context, file: File): Boolean = try {
        val intent = shareIntent(context, file)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private fun pdfsDir(context: Context): File = PdfExportFiles.pdfsDir(context)
