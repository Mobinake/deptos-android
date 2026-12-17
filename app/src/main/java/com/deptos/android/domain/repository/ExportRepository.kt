package com.deptos.android.domain.repository

import com.deptos.android.domain.model.CsvReport
import java.io.File

interface ExportRepository {
    suspend fun downloadCsv(report: CsvReport, year: Int): Result<File>
}
