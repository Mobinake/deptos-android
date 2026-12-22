package com.deptos.android.feature.leases

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.LeaseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class LeaseStatusFilter {
    ALL,
    ACTIVE,
    INACTIVE,
    ;

    companion object {
        fun fromName(value: String?): LeaseStatusFilter =
            entries.firstOrNull { it.name == value } ?: ALL
    }
}

enum class LeaseSortOrder {
    NAME_ASC,
    NAME_DESC,
    TERMS_DESC,
    ;

    companion object {
        fun fromName(value: String?): LeaseSortOrder =
            entries.firstOrNull { it.name == value } ?: NAME_ASC
    }
}

data class LeasesUiState(
    val loading: Boolean = true,
    val leases: List<Lease> = emptyList(),
    val query: String = "",
    val activeFilter: LeaseStatusFilter = LeaseStatusFilter.ALL,
    val sortOrder: LeaseSortOrder = LeaseSortOrder.NAME_ASC,
    val hasAnyData: Boolean = false,
    val canWrite: Boolean = false,
    val formVisible: Boolean = false,
    val detailVisible: Boolean = false,
    val detailLease: Lease? = null,
    val editingLocalId: String? = null,
    val form: LeaseForm = LeaseForm(),
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val termsError: Boolean = false,
    val deleting: Boolean = false,
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val error: ApiFailure? = null,
    val deleteCheck: DeleteCheck? = null,
    val deleteCheckLoading: Boolean = false,
    val deleteCheckError: ApiFailure? = null,
    val deleteCheckLocalId: String? = null,
    val deleteCheckVisible: Boolean = false,
    val duplicateWarning: DuplicateWarning? = null,
) {
    val activeOnly: Boolean get() = activeFilter == LeaseStatusFilter.ACTIVE

    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || activeFilter != LeaseStatusFilter.ALL
}

@HiltViewModel
class LeasesViewModel @Inject constructor(
    private val repository: LeaseRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
    private val json: Json,
) : ViewModel() {
    private var listJob: Job? = null
    private var latestLeases: List<Lease> = emptyList()

    private val _uiState = MutableStateFlow(
        LeasesUiState(
            query = savedStateHandle[QUERY_KEY] ?: "",
            activeFilter = savedStateHandle.get<String>(FILTER_KEY)?.let(LeaseStatusFilter::fromName)
                ?: if (savedStateHandle.get<Boolean>(ACTIVE_KEY) == true) {
                    LeaseStatusFilter.ACTIVE
                } else {
                    LeaseStatusFilter.ALL
                },
            sortOrder = LeaseSortOrder.fromName(savedStateHandle[SORT_KEY]),
            canWrite = canWrite(),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            detailVisible = savedStateHandle.get<Boolean>(DETAIL_VISIBLE_KEY) == true,
            editingLocalId = savedStateHandle[EDITING_KEY],
            form = restoreForm(),
        ),
    )
    val uiState: StateFlow<LeasesUiState> = _uiState.asStateFlow()

    init {
        observeList()
        restoreDetail()
        openRouteLease()
    }

    fun onQueryChange(query: String) {
        savedStateHandle[QUERY_KEY] = query
        _uiState.update { state ->
            state.copy(
                query = query,
                leases = applyFilterAndSort(latestLeases, state.activeFilter, state.sortOrder, query),
            )
        }
    }

    fun onActiveOnlyChange(value: Boolean) {
        onActiveFilterChange(if (value) LeaseStatusFilter.ACTIVE else LeaseStatusFilter.ALL)
    }

    fun onActiveFilterChange(filter: LeaseStatusFilter) {
        savedStateHandle[FILTER_KEY] = filter.name
        savedStateHandle[ACTIVE_KEY] = filter == LeaseStatusFilter.ACTIVE
        _uiState.update { state ->
            state.copy(
                activeFilter = filter,
                leases = applyFilterAndSort(latestLeases, filter, state.sortOrder, state.query),
            )
        }
    }

    fun onSortOrderChange(order: LeaseSortOrder) {
        savedStateHandle[SORT_KEY] = order.name
        _uiState.update { state ->
            state.copy(
                sortOrder = order,
                leases = applyFilterAndSort(latestLeases, state.activeFilter, order, state.query),
            )
        }
    }

    fun clearFilters() {
        savedStateHandle[QUERY_KEY] = ""
        savedStateHandle[FILTER_KEY] = LeaseStatusFilter.ALL.name
        savedStateHandle[ACTIVE_KEY] = false
        _uiState.update { state ->
            state.copy(
                query = "",
                activeFilter = LeaseStatusFilter.ALL,
                leases = applyFilterAndSort(latestLeases, LeaseStatusFilter.ALL, state.sortOrder, ""),
            )
        }
    }

    fun openCreateForm() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = LeaseForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[DETAIL_VISIBLE_KEY] = false
        savedStateHandle[DETAIL_LOCAL_ID_KEY] = null
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                detailVisible = false,
                detailLease = null,
                editingLocalId = null,
                nameError = false,
                termsError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun openLease(lease: Lease) {
        if (_uiState.value.canWrite) openEditForm(lease) else openReadOnlyDetail(lease)
    }

    private fun openReadOnlyDetail(lease: Lease) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[DETAIL_VISIBLE_KEY] = true
        savedStateHandle[DETAIL_LOCAL_ID_KEY] = lease.localId
        _uiState.update {
            it.copy(detailVisible = true, detailLease = lease, error = null)
        }
    }

    fun closeDetail() {
        savedStateHandle[DETAIL_VISIBLE_KEY] = false
        savedStateHandle[DETAIL_LOCAL_ID_KEY] = null
        _uiState.update { it.copy(detailVisible = false, detailLease = null) }
    }

    fun openEditForm(lease: Lease) {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = lease.toForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = lease.localId
        savedStateHandle[DETAIL_VISIBLE_KEY] = false
        savedStateHandle[DETAIL_LOCAL_ID_KEY] = null
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                detailVisible = false,
                detailLease = null,
                editingLocalId = lease.localId,
                nameError = false,
                termsError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun closeForm() {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_VISIBLE_KEY] = false
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[FORM_KEY] = null
        _uiState.update {
            it.copy(
                formVisible = false,
                editingLocalId = null,
                form = LeaseForm(),
                nameError = false,
                termsError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun onFormChange(form: LeaseForm) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        _uiState.update {
            it.copy(
                form = form,
                nameError = false,
                termsError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val nameError = current.form.name.isBlank()
        val terms = current.form.numberOfTerms.trim().toIntOrNull()
        val termsError = terms == null || terms !in TERMS_RANGE
        if (nameError || termsError) {
            _uiState.update { it.copy(nameError = nameError, termsError = termsError) }
            return
        }

        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val draft = current.form.toDraft()
            if (current.duplicateWarning == null) {
                val warning = repository.duplicateWarning(current.editingLocalId, draft)
                if (warning != null) {
                    _uiState.update { it.copy(saving = false, duplicateWarning = warning) }
                    return@launch
                }
            }
            val result = if (current.editingLocalId == null) {
                repository.create(draft)
            } else {
                repository.update(current.editingLocalId, draft)
            }
            result
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    savedStateHandle[EDITING_KEY] = null
                    savedStateHandle[FORM_KEY] = null
                    savedStateHandle[DETAIL_VISIBLE_KEY] = false
                    savedStateHandle[DETAIL_LOCAL_ID_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            saved = true,
                            formVisible = false,
                            detailVisible = false,
                            detailLease = null,
                            editingLocalId = null,
                            form = LeaseForm(),
                            nameError = false,
                            termsError = false,
                            error = null,
                            duplicateWarning = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun deleteLease(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving) return
        _uiState.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            repository.delete(localId)
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    savedStateHandle[EDITING_KEY] = null
                    savedStateHandle[FORM_KEY] = null
                    savedStateHandle[DETAIL_VISIBLE_KEY] = false
                    savedStateHandle[DETAIL_LOCAL_ID_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            deleting = false,
                            deleted = true,
                            formVisible = false,
                            detailVisible = false,
                            detailLease = null,
                            editingLocalId = null,
                            form = LeaseForm(),
                            error = null,
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(deleting = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun requestDelete(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving) return
        val serverId = current.detailLease?.takeIf { it.localId == localId }?.serverId
            ?: latestLeases.firstOrNull { it.localId == localId }?.serverId
        _uiState.update {
            it.copy(
                deleteCheckVisible = true,
                deleteCheckLocalId = localId,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = serverId != null,
                error = null,
            )
        }
        if (serverId == null) return
        viewModelScope.launch {
            repository.deleteCheck(serverId)
                .onSuccess { check ->
                    _uiState.update { state ->
                        if (state.deleteCheckLocalId != localId) {
                            state
                        } else {
                            state.copy(deleteCheck = check, deleteCheckLoading = false, deleteCheckError = null)
                        }
                    }
                }
                .onFailure { failure ->
                    _uiState.update { state ->
                        if (state.deleteCheckLocalId != localId) {
                            state
                        } else {
                            state.copy(
                                deleteCheck = null,
                                deleteCheckLoading = false,
                                deleteCheckError = failure as? ApiFailure,
                            )
                        }
                    }
                }
        }
    }

    fun cancelDelete() {
        if (_uiState.value.deleting) return
        _uiState.update {
            it.copy(
                deleteCheckVisible = false,
                deleteCheckLocalId = null,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = false,
            )
        }
    }

    fun confirmDelete() {
        val current = _uiState.value
        val localId = current.deleteCheckLocalId ?: return
        if (current.deleteCheck?.blocked == true) return
        _uiState.update {
            it.copy(
                deleteCheckVisible = false,
                deleteCheckLocalId = null,
                deleteCheck = null,
                deleteCheckError = null,
                deleteCheckLoading = false,
            )
        }
        deleteLease(localId)
    }

    fun retryConflict(localId: String) {
        if (!_uiState.value.canWrite) return
        viewModelScope.launch {
            repository.retryConflict(localId)
                .onFailure { failure ->
                    _uiState.update { it.copy(error = failure as? ApiFailure) }
                }
        }
    }

    fun discardLocalChange(localId: String) {
        if (!_uiState.value.canWrite) return
        viewModelScope.launch {
            repository.discardLocalChange(localId)
                .onFailure { failure ->
                    _uiState.update { it.copy(error = failure as? ApiFailure) }
                }
        }
    }

    fun consumeSaved() {
        _uiState.update { it.copy(saved = false) }
    }

    fun consumeDeleted() {
        _uiState.update { it.copy(deleted = false) }
    }

    private fun observeList() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            repository.observeLeases(null).collect { leases ->
                latestLeases = leases
                _uiState.update { current ->
                    val detail = current.detailLease?.let { open ->
                        leases.firstOrNull { it.localId == open.localId } ?: open
                    }
                    current.copy(
                        leases = applyFilterAndSort(leases, current.activeFilter, current.sortOrder, current.query),
                        detailLease = detail,
                        loading = false,
                        hasAnyData = leases.isNotEmpty(),
                    )
                }
            }
        }
    }

    private fun applyFilterAndSort(
        leases: List<Lease>,
        filter: LeaseStatusFilter,
        sortOrder: LeaseSortOrder,
        query: String,
    ): List<Lease> {
        val needle = query.trim().lowercase(Locale.ROOT)
        val filtered = leases.filter { lease ->
            val matchesStatus = when (filter) {
                LeaseStatusFilter.ALL -> true
                LeaseStatusFilter.ACTIVE -> lease.active
                LeaseStatusFilter.INACTIVE -> !lease.active
            }
            val matchesQuery = needle.isEmpty() ||
                lease.name.lowercase(Locale.ROOT).contains(needle) ||
                lease.description.orEmpty().lowercase(Locale.ROOT).contains(needle)
            matchesStatus && matchesQuery
        }
        return when (sortOrder) {
            LeaseSortOrder.NAME_ASC -> filtered.sortedWith(
                compareBy<Lease> { it.name.lowercase(Locale.ROOT) }.thenBy { it.localId },
            )
            LeaseSortOrder.NAME_DESC -> filtered.sortedWith(
                compareByDescending<Lease> { it.name.lowercase(Locale.ROOT) }.thenBy { it.localId },
            )
            LeaseSortOrder.TERMS_DESC -> filtered.sortedWith(
                compareByDescending<Lease> { it.numberOfTerms }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
                    .thenBy { it.localId },
            )
        }
    }

    private fun openRouteLease() {
        val localId = savedStateHandle.get<String>(OPEN_LOCAL_ID_KEY)?.takeIf { it.isNotBlank() }
        val serverId = savedStateHandle.get<Int>(OPEN_SERVER_ID_KEY)
        if (localId == null && serverId == null) return
        savedStateHandle[OPEN_LOCAL_ID_KEY] = null
        savedStateHandle[OPEN_SERVER_ID_KEY] = null
        viewModelScope.launch {
            val resolved = serverId?.let { repository.findLocalIdByServerId(it) } ?: localId ?: return@launch
            val lease = repository.observeLease(resolved).first() ?: return@launch
            openLease(lease)
        }
    }

    private fun restoreDetail() {
        if (!_uiState.value.detailVisible) return
        val localId = savedStateHandle.get<String>(DETAIL_LOCAL_ID_KEY)
        if (localId.isNullOrBlank()) {
            _uiState.update { it.copy(detailVisible = false, detailLease = null) }
            return
        }
        viewModelScope.launch {
            val lease = repository.observeLease(localId).first()
            if (lease == null) {
                closeDetail()
            } else {
                _uiState.update { it.copy(detailLease = lease) }
            }
        }
    }

    private fun restoreForm(): LeaseForm =
        savedStateHandle.get<String>(FORM_KEY)
            ?.let { encoded -> runCatching { json.decodeFromString<LeaseForm>(encoded) }.getOrNull() }
            ?: LeaseForm()

    private fun canWrite(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.LEASE_WRITE)
    }

    private companion object {
        const val QUERY_KEY = "leases_query"
        const val ACTIVE_KEY = "leases_active_only"
        const val FILTER_KEY = "leases_status_filter"
        const val SORT_KEY = "leases_sort"
        const val FORM_KEY = "lease_form"
        const val FORM_VISIBLE_KEY = "lease_form_visible"
        const val DETAIL_VISIBLE_KEY = "lease_detail_visible"
        const val DETAIL_LOCAL_ID_KEY = "lease_detail_local_id"
        const val EDITING_KEY = "lease_editing_local_id"
        const val OPEN_LOCAL_ID_KEY = "openLocalId"
        const val OPEN_SERVER_ID_KEY = "openServerId"
        val TERMS_RANGE = 1..1200
    }
}
