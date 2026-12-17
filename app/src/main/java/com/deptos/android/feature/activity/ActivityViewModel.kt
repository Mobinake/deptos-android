package com.deptos.android.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.domain.repository.DashboardRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ActivityUiState(
    val year: Int,
    val loading: Boolean = true,
    val activity: AnnualActivity? = null,
    val refreshing: Boolean = false,
    val error: ApiFailure? = null,
)

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val repository: DashboardRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ActivityUiState(year = currentYear()))
    val uiState: StateFlow<ActivityUiState> = _uiState.asStateFlow()
    private var observeJob: Job? = null
    private var refreshJob: Job? = null

    init {
        observe(_uiState.value.year)
        refresh()
    }

    fun previousYear() {
        selectYear(_uiState.value.year - 1)
    }

    fun nextYear() {
        selectYear(_uiState.value.year + 1)
    }

    fun selectYear(year: Int) {
        val clamped = year.coerceIn(MIN_YEAR, MAX_YEAR)
        if (clamped == _uiState.value.year) return
        refreshJob?.cancel()
        _uiState.update {
            it.copy(
                year = clamped,
                activity = null,
                loading = true,
                refreshing = false,
                error = null,
            )
        }
        observe(clamped)
        refresh()
    }

    fun refresh() {
        val current = _uiState.value
        if (current.refreshing) return
        val year = current.year
        _uiState.update { it.copy(refreshing = true, error = null) }
        refreshJob = viewModelScope.launch {
            repository.refreshActivity(year)
                .onSuccess { activity ->
                    if (_uiState.value.year != year) return@onSuccess
                    _uiState.update {
                        it.copy(
                            activity = activity,
                            loading = false,
                            refreshing = false,
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    if (_uiState.value.year != year) return@onFailure
                    _uiState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error = failure as? ApiFailure,
                        )
                    }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observe(year: Int) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeActivity(year).collect { activity ->
                if (_uiState.value.year != year) return@collect
                _uiState.update { it.copy(activity = activity, loading = false) }
            }
        }
    }

    companion object {
        const val MIN_YEAR = 2000
        const val MAX_YEAR = 2100

        fun currentYear(): Int = LocalDate.now(ZoneOffset.UTC).year
    }
}
