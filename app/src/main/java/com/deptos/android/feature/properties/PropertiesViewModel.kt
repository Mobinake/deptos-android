package com.deptos.android.feature.properties

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class PropertyStatusFilter(val status: String?) {
    ALL(null),
    VACANT(Property.STATUS_VACANT),
    OCCUPIED(Property.STATUS_OCCUPIED),
    ;

    companion object {
        fun fromName(value: String?): PropertyStatusFilter =
            entries.firstOrNull { it.name == value } ?: ALL
    }
}

enum class PropertySortOrder {
    NAME_ASC,
    NAME_DESC,
    PRICE_ASC,
    PRICE_DESC,
    ;

    companion object {
        fun fromName(value: String?): PropertySortOrder =
            entries.firstOrNull { it.name == value } ?: NAME_ASC
    }
}

data class PropertiesUiState(
    val loading: Boolean = true,
    val properties: List<Property> = emptyList(),
    val buildings: List<Property> = emptyList(),
    val availableFloors: List<String> = emptyList(),
    val query: String = "",
    val kindFilter: PropertyKind? = null,
    val statusFilter: PropertyStatusFilter = PropertyStatusFilter.ALL,
    val buildingFilterId: Int? = null,
    val floorFilter: String = "",
    val sortOrder: PropertySortOrder = PropertySortOrder.NAME_ASC,
    val hasAnyData: Boolean = false,
    val canWrite: Boolean = false,
    val formVisible: Boolean = false,
    val editingLocalId: String? = null,
    val form: PropertyForm = PropertyForm(),
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val floorError: Boolean = false,
    val surfaceError: Boolean = false,
    val priceError: Boolean = false,
    val detailLocalId: String? = null,
    val detail: Property? = null,
    val deleting: Boolean = false,
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val error: ApiFailure? = null,
    val deleteCheck: DeleteCheck? = null,
    val deleteCheckLoading: Boolean = false,
    val deleteCheckError: ApiFailure? = null,
    val deleteCheckLocalId: String? = null,
    val deleteCheckVisible: Boolean = false,
    val duplicateWarning: DuplicateWarning? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() ||
            kindFilter != null ||
            statusFilter != PropertyStatusFilter.ALL ||
            buildingFilterId != null ||
            floorFilter.isNotBlank()
}

@HiltViewModel
class PropertiesViewModel @Inject constructor(
    private val repository: PropertyRepository,
    private val realmRepository: RealmRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
    private val json: Json,
) : ViewModel() {
    private var listJob: Job? = null
    private var allJob: Job? = null
    private var detailJob: Job? = null
    private var latestProperties: List<Property> = emptyList()
    private var allProperties: List<Property> = emptyList()

    private val _uiState = MutableStateFlow(
        PropertiesUiState(
            query = savedStateHandle[QUERY_KEY] ?: "",
            kindFilter = savedStateHandle.get<String>(KIND_KEY)?.let(PropertyKind::fromWire),
            statusFilter = PropertyStatusFilter.fromName(savedStateHandle[STATUS_KEY]),
            buildingFilterId = savedStateHandle[BUILDING_FILTER_KEY],
            floorFilter = savedStateHandle[FLOOR_FILTER_KEY] ?: "",
            sortOrder = PropertySortOrder.fromName(savedStateHandle[SORT_KEY]),
            canWrite = canWrite(),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            editingLocalId = savedStateHandle[EDITING_KEY],
            form = restoreForm(),
            detailLocalId = savedStateHandle[DETAIL_KEY],
        ),
    )
    val uiState: StateFlow<PropertiesUiState> = _uiState.asStateFlow()

    init {
        observeList()
        observeHasData()
        openRouteDetail()
        viewModelScope.launch {
            realmRepository.observe().collect { org ->
                val symbol = org?.currencySymbol?.takeIf { it.isNotBlank() }
                    ?: Organization.DEFAULT_CURRENCY_SYMBOL
                _uiState.update { it.copy(currencySymbol = symbol) }
            }
        }
    }

    fun onQueryChange(value: String) {
        savedStateHandle[QUERY_KEY] = value
        _uiState.update { it.copy(query = value) }
        observeList()
    }

    fun onKindFilterChange(kind: PropertyKind?) {
        savedStateHandle[KIND_KEY] = kind?.wire
        _uiState.update { it.copy(kindFilter = kind) }
        observeList()
    }

    fun onStatusFilterChange(filter: PropertyStatusFilter) {
        savedStateHandle[STATUS_KEY] = filter.name
        _uiState.update { state ->
            val updated = state.copy(statusFilter = filter)
            updated.copy(properties = applyFiltersAndSort(latestProperties, updated))
        }
    }

    fun onBuildingFilterChange(buildingServerId: Int?) {
        savedStateHandle[BUILDING_FILTER_KEY] = buildingServerId
        savedStateHandle[FLOOR_FILTER_KEY] = ""
        _uiState.update { state ->
            val updated = state.copy(
                buildingFilterId = buildingServerId,
                floorFilter = "",
                availableFloors = computeAvailableFloors(allProperties, buildingServerId),
            )
            updated.copy(properties = applyFiltersAndSort(latestProperties, updated))
        }
    }

    fun onFloorFilterChange(floor: String) {
        savedStateHandle[FLOOR_FILTER_KEY] = floor
        _uiState.update { state ->
            val updated = state.copy(floorFilter = floor)
            updated.copy(properties = applyFiltersAndSort(latestProperties, updated))
        }
    }

    fun onSortOrderChange(order: PropertySortOrder) {
        savedStateHandle[SORT_KEY] = order.name
        _uiState.update { state ->
            val updated = state.copy(sortOrder = order)
            updated.copy(properties = applyFiltersAndSort(latestProperties, updated))
        }
    }

    fun clearFilters() {
        savedStateHandle[QUERY_KEY] = ""
        savedStateHandle[KIND_KEY] = null
        savedStateHandle[STATUS_KEY] = PropertyStatusFilter.ALL.name
        savedStateHandle[BUILDING_FILTER_KEY] = null
        savedStateHandle[FLOOR_FILTER_KEY] = ""
        _uiState.update {
            it.copy(
                query = "",
                kindFilter = null,
                statusFilter = PropertyStatusFilter.ALL,
                buildingFilterId = null,
                floorFilter = "",
                availableFloors = computeAvailableFloors(allProperties, null),
            )
        }
        observeList()
    }

    fun openCreateForm() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = PropertyForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[DETAIL_KEY] = null
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = null,
                detailLocalId = null,
                detail = null,
                nameError = false,
                floorError = false,
                surfaceError = false,
                priceError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun openEditForm(property: Property) {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = property.toForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = property.localId
        savedStateHandle[DETAIL_KEY] = null
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = property.localId,
                detailLocalId = null,
                detail = null,
                nameError = false,
                floorError = false,
                surfaceError = false,
                priceError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun openDuplicateForm(property: Property) {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val form = property.toDuplicateForm()
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        savedStateHandle[DETAIL_KEY] = null
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                form = form,
                formVisible = true,
                editingLocalId = null,
                detailLocalId = null,
                detail = null,
                nameError = false,
                floorError = false,
                surfaceError = false,
                priceError = false,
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
                form = PropertyForm(),
                nameError = false,
                floorError = false,
                surfaceError = false,
                priceError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun onFormChange(form: PropertyForm) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[FORM_KEY] = json.encodeToString(form)
        _uiState.update {
            it.copy(
                form = form,
                nameError = false,
                floorError = false,
                surfaceError = false,
                priceError = false,
                error = null,
                duplicateWarning = null,
            )
        }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving || current.deleting) return
        val validation = validate(current.form)
        if (!validation.valid) {
            _uiState.update {
                it.copy(
                    nameError = validation.nameError,
                    floorError = validation.floorError,
                    surfaceError = validation.surfaceError,
                    priceError = validation.priceError,
                )
            }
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
                    savedStateHandle[DETAIL_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            saved = true,
                            formVisible = false,
                            editingLocalId = null,
                            form = PropertyForm(),
                            detailLocalId = null,
                            detail = null,
                            nameError = false,
                            surfaceError = false,
                            priceError = false,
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

    fun openDetail(localId: String) {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        savedStateHandle[DETAIL_KEY] = localId
        detailJob?.cancel()
        _uiState.update { it.copy(detailLocalId = localId, detail = null) }
        detailJob = viewModelScope.launch {
            repository.observeProperty(localId).collect { property ->
                _uiState.update { it.copy(detail = property) }
            }
        }
    }

    fun closeDetail() {
        val current = _uiState.value
        if (current.saving || current.deleting) return
        detailJob?.cancel()
        savedStateHandle[DETAIL_KEY] = null
        _uiState.update { it.copy(detailLocalId = null, detail = null) }
    }

    fun deleteProperty(localId: String) {
        val current = _uiState.value
        if (!current.canWrite || current.deleting || current.saving) return
        _uiState.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            repository.delete(localId)
                .onSuccess {
                    detailJob?.cancel()
                    savedStateHandle[DETAIL_KEY] = null
                    _uiState.update { state ->
                        state.copy(
                            deleting = false,
                            deleted = true,
                            detailLocalId = null,
                            detail = null,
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
        val serverId = current.detail?.takeIf { it.localId == localId }?.serverId
            ?: latestProperties.firstOrNull { it.localId == localId }?.serverId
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
        deleteProperty(localId)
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

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun observeList() {
        listJob?.cancel()
        val state = _uiState.value
        listJob = viewModelScope.launch {
            repository.observeProperties(state.query, state.kindFilter).collect { properties ->
                latestProperties = properties
                _uiState.update { current ->
                    current.copy(
                        properties = applyFiltersAndSort(properties, current),
                        loading = false,
                    )
                }
            }
        }
    }

    private fun observeHasData() {
        allJob?.cancel()
        allJob = viewModelScope.launch {
            repository.observeProperties("", null).collect { properties ->
                allProperties = properties
                val buildings = properties.filter { it.type == PropertyKind.BUILDING }
                _uiState.update { state ->
                    state.copy(
                        hasAnyData = properties.isNotEmpty(),
                        buildings = buildings,
                        availableFloors = computeAvailableFloors(properties, state.buildingFilterId),
                    )
                }
            }
        }
    }

    private fun openRouteDetail() {
        val localId = savedStateHandle.get<String>(OPEN_LOCAL_ID_KEY)?.takeIf { it.isNotBlank() }
        val serverId = savedStateHandle.get<Int>(OPEN_SERVER_ID_KEY)
        if (localId == null && serverId == null) {
            restoreDetail()
            return
        }
        savedStateHandle[OPEN_LOCAL_ID_KEY] = null
        savedStateHandle[OPEN_SERVER_ID_KEY] = null
        if (serverId == null) {
            openDetail(localId!!)
            return
        }
        viewModelScope.launch {
            val resolved = repository.findLocalIdByServerId(serverId) ?: localId ?: return@launch
            openDetail(resolved)
        }
    }

    private fun restoreDetail() {
        val localId = _uiState.value.detailLocalId ?: return
        detailJob = viewModelScope.launch {
            repository.observeProperty(localId).collect { property ->
                _uiState.update { it.copy(detail = property) }
            }
        }
    }

    private fun restoreForm(): PropertyForm =
        savedStateHandle.get<String>(FORM_KEY)
            ?.let { encoded -> runCatching { json.decodeFromString<PropertyForm>(encoded) }.getOrNull() }
            ?: PropertyForm()

    private fun validate(form: PropertyForm): Validation = Validation(
        nameError = form.name.isBlank(),
        floorError = form.floor.trim().length > MAX_FLOOR_LENGTH,
        surfaceError = form.surface.isNotBlank() && !DECIMAL_REGEX.matches(form.surface.trim()),
        priceError = form.price.isNotBlank() && !DECIMAL_REGEX.matches(form.price.trim()),
    )

    private fun canWrite(): Boolean {
        val user = (auth.state.value as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.PROPERTY_WRITE)
    }

    private fun applyFiltersAndSort(
        properties: List<Property>,
        state: PropertiesUiState,
    ): List<Property> {
        val buildingId = state.buildingFilterId
        val floor = state.floorFilter.trim()
        val filtered = properties.filter { property ->
            (state.statusFilter.status == null || property.status == state.statusFilter.status) &&
                (buildingId == null || property.parentId == buildingId) &&
                (floor.isEmpty() || property.floor.orEmpty().trim().equals(floor, ignoreCase = true))
        }
        return when (state.sortOrder) {
            PropertySortOrder.NAME_ASC -> filtered.sortedWith(compareBy(::normalizedName).thenBy { it.localId })
            PropertySortOrder.NAME_DESC -> filtered.sortedWith(
                compareByDescending<Property>(::normalizedName).thenBy { it.localId },
            )
            PropertySortOrder.PRICE_ASC -> filtered.sortedWith(
                Comparator { a, b ->
                    comparePrices(a.price, b.price, descending = false)
                        .takeIf { it != 0 }
                        ?: compareBy(::normalizedName).thenBy { it.localId }.compare(a, b)
                },
            )
            PropertySortOrder.PRICE_DESC -> filtered.sortedWith(
                Comparator { a, b ->
                    comparePrices(a.price, b.price, descending = true)
                        .takeIf { it != 0 }
                        ?: compareBy(::normalizedName).thenBy { it.localId }.compare(a, b)
                },
            )
        }
    }

    private fun normalizedName(property: Property): String = property.name.lowercase(Locale.ROOT)

    private fun comparePrices(first: String?, second: String?, descending: Boolean): Int {
        val a = first?.trim()?.toBigDecimalOrNull()
        val b = second?.trim()?.toBigDecimalOrNull()
        return when {
            a == null && b == null -> 0
            a == null -> 1
            b == null -> -1
            descending -> b.compareTo(a)
            else -> a.compareTo(b)
        }
    }

    private fun computeAvailableFloors(
        properties: List<Property>,
        buildingFilterId: Int?,
    ): List<String> = properties
        .asSequence()
        .filter { buildingFilterId == null || it.parentId == buildingFilterId }
        .mapNotNull { it.floor?.trim()?.takeIf { floor -> floor.isNotEmpty() } }
        .distinct()
        .sortedWith(String.CASE_INSENSITIVE_ORDER)
        .toList()

    private data class Validation(
        val nameError: Boolean,
        val floorError: Boolean,
        val surfaceError: Boolean,
        val priceError: Boolean,
    ) {
        val valid: Boolean get() = !nameError && !floorError && !surfaceError && !priceError
    }

    private companion object {
        const val QUERY_KEY = "properties_query"
        const val KIND_KEY = "properties_kind"
        const val STATUS_KEY = "properties_status"
        const val BUILDING_FILTER_KEY = "properties_building_filter"
        const val FLOOR_FILTER_KEY = "properties_floor_filter"
        const val SORT_KEY = "properties_sort"
        const val FORM_KEY = "property_form"
        const val FORM_VISIBLE_KEY = "property_form_visible"
        const val EDITING_KEY = "property_editing_local_id"
        const val DETAIL_KEY = "property_detail_local_id"
        const val OPEN_LOCAL_ID_KEY = "openLocalId"
        const val OPEN_SERVER_ID_KEY = "openServerId"
        const val MAX_FLOOR_LENGTH = 40
        val DECIMAL_REGEX = Regex("^\\d+(\\.\\d{1,2})?$")
    }
}
