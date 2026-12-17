package com.deptos.android.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.repository.ExportRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExportedCsv(
    val report: CsvReport,
    val year: Int,
    val file: File,
)

data class CsvExportUiState(
    val exporting: CsvReport? = null,
    val lastExported: ExportedCsv? = null,
    val error: ApiFailure? = null,
)

@HiltViewModel
class CsvExportViewModel @Inject constructor(
    private val exportRepository: ExportRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CsvExportUiState())
    val uiState: StateFlow<CsvExportUiState> = _uiState.asStateFlow()

    fun export(report: CsvReport, year: Int) {
        if (_uiState.value.exporting != null) return
        _uiState.update { it.copy(exporting = report, lastExported = null, error = null) }
        viewModelScope.launch {
            exportRepository.downloadCsv(report, year)
                .onSuccess { file ->
                    _uiState.update {
                        it.copy(
                            exporting = null,
                            lastExported = ExportedCsv(report = report, year = year, file = file),
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update {
                        it.copy(exporting = null, error = failure as? ApiFailure)
                    }
                }
        }
    }

    /** La UI comparte el archivo y avisa el resultado; si no hay app destino se muestra el error. */
    fun onShared(shared: Boolean) {
        _uiState.update {
            if (shared) {
                it.copy(lastExported = null)
            } else {
                it.copy(
                    lastExported = null,
                    error = ApiFailure.Server(0, SHARE_UNAVAILABLE_MESSAGE),
                )
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private companion object {
        const val SHARE_UNAVAILABLE_MESSAGE = "No hay una aplicación disponible para compartir el archivo."
    }
}
