package com.deptos.android.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.domain.repository.SearchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val localResults: SearchResults = SearchResults(),
    val remoteResults: SearchResults? = null,
    val loadingRemote: Boolean = false,
    val error: ApiFailure? = null,
) {
    val results: SearchResults
        get() = remoteResults ?: localResults
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: SearchRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private var localJob: Job? = null
    private var remoteJob: Job? = null

    private val _uiState = MutableStateFlow(
        SearchUiState(query = savedStateHandle[QUERY_KEY] ?: ""),
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        observeLocal(_uiState.value.query)
    }

    fun onQueryChange(value: String) {
        savedStateHandle[QUERY_KEY] = value
        remoteJob?.cancel()
        _uiState.update {
            it.copy(
                query = value,
                remoteResults = null,
                loadingRemote = false,
                error = null,
            )
        }
        observeLocal(value)
    }

    fun submitSearch() {
        val query = _uiState.value.query.trim()
        remoteJob?.cancel()
        if (query.isEmpty()) {
            _uiState.update {
                it.copy(remoteResults = SearchResults(), loadingRemote = false, error = null)
            }
            return
        }
        _uiState.update { it.copy(loadingRemote = true, error = null) }
        remoteJob = viewModelScope.launch {
            repository.searchRemote(query)
                .onSuccess { results ->
                    _uiState.update { state ->
                        if (state.query.trim() == query) {
                            state.copy(remoteResults = results, loadingRemote = false, error = null)
                        } else {
                            state
                        }
                    }
                }
                .onFailure { failure ->
                    _uiState.update { state ->
                        if (state.query.trim() == query) {
                            state.copy(loadingRemote = false, error = failure as? ApiFailure)
                        } else {
                            state
                        }
                    }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observeLocal(query: String) {
        localJob?.cancel()
        localJob = viewModelScope.launch {
            repository.observeLocalResults(query).collect { results ->
                _uiState.update { it.copy(localResults = results) }
            }
        }
    }

    private companion object {
        const val QUERY_KEY = "search_query"
    }
}
