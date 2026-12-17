package com.deptos.android.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.domain.repository.SearchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SearchCategory {
    ALL,
    PROPERTIES,
    LEASES,
    TENANTS,
    ;

    companion object {
        fun fromName(value: String?): SearchCategory =
            entries.firstOrNull { it.name == value } ?: ALL
    }
}

data class SearchUiState(
    val query: String = "",
    val category: SearchCategory = SearchCategory.ALL,
    val recentQueries: List<String> = emptyList(),
    val localResults: SearchResults = SearchResults(),
    val remoteResults: SearchResults? = null,
    val loadingRemote: Boolean = false,
    val error: ApiFailure? = null,
) {
    val results: SearchResults
        get() = remoteResults ?: localResults

    val visibleResults: SearchResults
        get() = when (category) {
            SearchCategory.ALL -> results
            SearchCategory.PROPERTIES -> SearchResults(properties = results.properties)
            SearchCategory.LEASES -> SearchResults(leases = results.leases)
            SearchCategory.TENANTS -> SearchResults(tenants = results.tenants)
        }

    val isRemote: Boolean get() = remoteResults != null

    val hasCategoryFilter: Boolean get() = category != SearchCategory.ALL
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: SearchRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private var localJob: Job? = null
    private var remoteJob: Job? = null

    private val _uiState = MutableStateFlow(
        SearchUiState(
            query = savedStateHandle[QUERY_KEY] ?: "",
            category = SearchCategory.fromName(savedStateHandle[CATEGORY_KEY]),
            recentQueries = savedStateHandle.get<ArrayList<String>>(RECENT_KEY).orEmpty(),
        ),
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

    fun clearQuery() {
        savedStateHandle[QUERY_KEY] = ""
        remoteJob?.cancel()
        _uiState.update {
            it.copy(
                query = "",
                remoteResults = null,
                loadingRemote = false,
                error = null,
            )
        }
        observeLocal("")
    }

    fun onCategoryChange(category: SearchCategory) {
        savedStateHandle[CATEGORY_KEY] = category.name
        _uiState.update { it.copy(category = category) }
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
        val recent = (listOf(query) + _uiState.value.recentQueries)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_RECENT_QUERIES)
        savedStateHandle[RECENT_KEY] = ArrayList(recent)
        _uiState.update { it.copy(loadingRemote = true, error = null, recentQueries = recent) }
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
        const val CATEGORY_KEY = "search_category"
        const val RECENT_KEY = "search_recent"
        const val MAX_RECENT_QUERIES = 5
    }
}
