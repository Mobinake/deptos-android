package com.deptos.android.feature.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.consolidateReminders
import com.deptos.android.domain.repository.ReminderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RemindersUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val unpaidDaysInput: String = "0",
    val contractDaysInput: String = "30",
    val documentDaysInput: String = "30",
    val appliedThresholds: ReminderThresholds = ReminderThresholds(),
    val generatedAt: String? = null,
    val reminders: List<TenantReminder> = emptyList(),
    val error: ApiFailure? = null,
    val thresholdsError: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && error == null && reminders.isEmpty()

    val hasReminders: Boolean get() = reminders.isNotEmpty()
}

@HiltViewModel
class RemindersViewModel @Inject constructor(
    private val repository: ReminderRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(RemindersUiState())
    val uiState: StateFlow<RemindersUiState> = _uiState.asStateFlow()

    init {
        load(ReminderThresholds())
    }

    fun updateUnpaidDays(value: String) {
        _uiState.update { it.copy(unpaidDaysInput = sanitizeDays(value), thresholdsError = false) }
    }

    fun updateContractDays(value: String) {
        _uiState.update { it.copy(contractDaysInput = sanitizeDays(value), thresholdsError = false) }
    }

    fun updateDocumentDays(value: String) {
        _uiState.update { it.copy(documentDaysInput = sanitizeDays(value), thresholdsError = false) }
    }

    fun applyThresholds() {
        val current = _uiState.value
        if (current.refreshing) return
        val unpaid = current.unpaidDaysInput.toIntOrNull()
        val contract = current.contractDaysInput.toIntOrNull()
        val document = current.documentDaysInput.toIntOrNull()
        val thresholds = if (
            unpaid == null || contract == null || document == null ||
            unpaid !in DaysRange || contract !in DaysRange || document !in DaysRange
        ) {
            null
        } else {
            ReminderThresholds(
                unpaidDays = unpaid,
                contractDays = contract,
                documentDays = document,
            )
        }
        if (thresholds == null) {
            _uiState.update { it.copy(thresholdsError = true) }
            return
        }
        load(thresholds)
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        load(_uiState.value.appliedThresholds)
    }

    private fun load(thresholds: ReminderThresholds) {
        _uiState.update { it.copy(refreshing = true, error = null, thresholdsError = false) }
        viewModelScope.launch {
            repository.fetch(thresholds)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            appliedThresholds = result.thresholds,
                            generatedAt = result.generatedAt,
                            reminders = consolidateReminders(result.items),
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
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

    private fun sanitizeDays(value: String): String =
        value.filter { it.isDigit() }.take(MaxDaysDigits)

    private companion object {
        const val MaxDaysDigits = 4
        const val MaxDays = 3650
        val DaysRange = 0..MaxDays
    }
}
