package com.deptos.android.core.export

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.deptos.android.domain.model.CsvReport
import java.io.File

/**
 * Archivos CSV descargados: viven en `filesDir/exports/` y se comparten como `content://`
 * mediante el FileProvider `${applicationId}.fileprovider` (ver `res/xml/file_paths.xml`).
 */
object CsvExportFiles {
    const val EXPORTS_DIR = "exports"
    const val MIME_TYPE = "text/csv"

    fun exportsDir(context: Context): File {
        val dir = File(context.filesDir, EXPORTS_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun fileName(report: CsvReport, year: Int): String = "${report.wire}-$year.csv"

    fun targetFile(context: Context, report: CsvReport, year: Int): File =
        File(exportsDir(context), fileName(report, year))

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

    /** Devuelve `false` si el dispositivo no tiene ninguna app para recibir el CSV. */
    fun share(context: Context, file: File): Boolean = try {
        val intent = shareIntent(context, file)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
