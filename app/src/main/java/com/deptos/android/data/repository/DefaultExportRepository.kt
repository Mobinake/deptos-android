package com.deptos.android.data.repository

import android.content.Context
import com.deptos.android.core.export.CsvExportFiles
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.repository.ExportRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * Descarga un reporte CSV de la API y lo guarda en `filesDir/exports/`. La escritura es
 * atómica: se escribe un `.tmp` y recién al completarse se renombra al nombre final, así
 * un corte de red a mitad de descarga no deja un CSV truncado que después se comparta.
 */
@Singleton
class DefaultExportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val api: DeptosApi,
) : ExportRepository {
    override suspend fun downloadCsv(report: CsvReport, year: Int): Result<File> {
        val body = try {
            api.exportCsv(report = report.wire, year = year)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            return Result.failure(error.toApiFailure())
        }
        return try {
            val dir = CsvExportFiles.exportsDir(context)
            val target = CsvExportFiles.targetFile(context, report, year)
            val temp = File(dir, "${target.name}.tmp")
            try {
                body.use { responseBody ->
                    temp.outputStream().use { output -> responseBody.byteStream().copyTo(output) }
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            } catch (error: Throwable) {
                temp.delete()
                throw error
            }
            Result.success(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(ApiFailure.Server(0, SAVE_ERROR_MESSAGE))
        }
    }

    private companion object {
        const val SAVE_ERROR_MESSAGE = "No se pudo guardar el CSV en el dispositivo."
    }
}
