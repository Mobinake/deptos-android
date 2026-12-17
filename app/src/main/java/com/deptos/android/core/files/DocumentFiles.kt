package com.deptos.android.core.files

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

class DocumentFileTooLargeException : Exception("El archivo supera el límite de 25 MB.")

/**
 * Copia local de documentos en `filesDir/documents/` y apertura/compartición vía el
 * FileProvider `${applicationId}.fileprovider` (ver `res/xml/file_paths.xml`).
 */

object DocumentFiles {
    const val DOCUMENTS_DIR = "documents"
    const val MAX_BYTES = 25L * 1024L * 1024L
    const val TEMP_SUFFIX = ".tmp"

    private val ALLOWED_EXTENSIONS = setOf("pdf", "png", "jpg", "jpeg", "webp", "docx", "xlsx")

    private val MIME_BY_EXTENSION = mapOf(
        "pdf" to "application/pdf",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    )

    fun documentsDir(context: Context): File {
        val dir = File(context.filesDir, DOCUMENTS_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }

    fun isAllowedExtension(extension: String): Boolean =
        extension.lowercase() in ALLOWED_EXTENSIONS

    fun mimeTypeFor(name: String): String =
        MIME_BY_EXTENSION[extensionOf(name)] ?: "application/octet-stream"

    fun safeFileName(raw: String, fallback: String = "documento"): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base
            .filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' || it == ' ' }
            .replace(Regex("[\\s]+"), "_")
            .trim('_', '.')
        return cleaned.takeIf { it.isNotBlank() } ?: fallback
    }

    /**
     * Solo resuelve la ruta final: no crea directorios para poder llamarse desde Main
     * (p.ej. `localFile` en ViewModels). La creación ocurre en las operaciones de escritura
     * dentro de `Dispatchers.IO`.
     */
    fun targetFile(context: Context, name: String): File =
        File(File(context.filesDir, DOCUMENTS_DIR), safeFileName(name))

    fun localFile(context: Context, name: String): File = targetFile(context, name)

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun contentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, authority(context), file)

    fun displayName(context: Context, uri: Uri, fallback: String): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: fallback
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) cursor.getString(index) else null
                    } else {
                        null
                    }
                }
        }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: fallback
    }

    /**
     * Copia el contenido de [uri] a un archivo definitivo dentro de `filesDir/documents/`.
     * Escribe primero un `.tmp` y recién al completar renombra, para que un corte no deje
     * un documento truncado con el nombre final.
     */
    fun copyUriToDocuments(context: Context, uri: Uri, fileName: String): File {
        val dir = documentsDir(context)
        val safeName = safeFileName(fileName)
        if (!isAllowedExtension(extensionOf(safeName))) {
            throw IllegalArgumentException("Tipo de archivo no permitido.")
        }
        val target = File(dir, safeName)
        val temp = File(dir, "$safeName$TEMP_SUFFIX")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo leer el archivo seleccionado.")
        try {
            input.use { source ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) throw DocumentFileTooLargeException()
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        return target
    }

    fun shareIntent(context: Context, file: File, mimeType: String): Intent {
        val uri = contentUri(context, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun openIntent(context: Context, file: File, mimeType: String): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            val uri = contentUri(context, file)
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    fun share(context: Context, file: File, mimeType: String): Boolean = start(context, shareIntent(context, file, mimeType))

    fun open(context: Context, file: File, mimeType: String): Boolean = start(context, openIntent(context, file, mimeType))

    private fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
