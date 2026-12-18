package com.deptos.android.feature.templates

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateDraft
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.domain.repository.TemplateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TemplateForm(
    val name: String = "",
    val description: String = "",
    val kind: TemplateKind = TemplateKind.TEXT,
    val text: String = "",
)

data class TemplatesUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val templates: List<Template> = emptyList(),
    val query: String = "",
    val kindFilter: TemplateKind? = null,
    val canWrite: Boolean = false,
    val saving: Boolean = false,
    val error: ApiFailure? = null,
    val message: String? = null,
    val formVisible: Boolean = false,
    val editingId: Int? = null,
    val form: TemplateForm = TemplateForm(),
    val nameError: Boolean = false,
    val textError: Boolean = false,
)

private data class TemplateQuery(
    val query: String,
    val kind: TemplateKind?,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TemplatesViewModel @Inject constructor(
    private val repository: TemplateRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val queryFlow = MutableStateFlow(TemplateQuery("", null))
    private val _uiState = MutableStateFlow(
        TemplatesUiState(
            canWrite = canWrite(auth.state.value),
            formVisible = savedStateHandle.get<Boolean>(FORM_VISIBLE_KEY) == true,
            editingId = savedStateHandle[EDITING_KEY],
            form = TemplateForm(
                name = savedStateHandle[FORM_NAME_KEY] ?: "",
                description = savedStateHandle[FORM_DESC_KEY] ?: "",
                kind = TemplateKind.fromWire(savedStateHandle[FORM_KIND_KEY]),
                text = savedStateHandle[FORM_TEXT_KEY] ?: "",
            ),
        ),
    )
    val uiState: StateFlow<TemplatesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.state.collect { state ->
                _uiState.update { it.copy(canWrite = canWrite(state)) }
            }
        }
        viewModelScope.launch {
            queryFlow
                .flatMapLatest { query -> repository.observeTemplates(query.query, query.kind) }
                .collect { templates ->
                    _uiState.update { it.copy(templates = templates, loading = false) }
                }
        }
        refresh()
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
        queryFlow.value = TemplateQuery(value, _uiState.value.kindFilter)
    }

    fun onKindFilterChange(kind: TemplateKind?) {
        _uiState.update { it.copy(kindFilter = kind) }
        queryFlow.value = TemplateQuery(_uiState.value.query, kind)
    }

    fun refresh() {
        if (_uiState.value.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repository.refresh()
                .onSuccess { _uiState.update { it.copy(refreshing = false) } }
                .onFailure { failure ->
                    _uiState.update { it.copy(refreshing = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun openCreateForm() {
        if (!_uiState.value.canWrite) return
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = null
        clearFormKeys()
        _uiState.update {
            it.copy(
                formVisible = true,
                editingId = null,
                form = TemplateForm(),
                nameError = false,
                textError = false,
                error = null,
                message = null,
            )
        }
    }

    fun openEditForm(template: Template) {
        if (!_uiState.value.canWrite) return
        val form = TemplateForm(
            name = template.name,
            description = template.description.orEmpty(),
            kind = template.kind,
            text = template.text.orEmpty(),
        )
        savedStateHandle[FORM_VISIBLE_KEY] = true
        savedStateHandle[EDITING_KEY] = template.id
        persistForm(form)
        _uiState.update {
            it.copy(
                formVisible = true,
                editingId = template.id,
                form = form,
                nameError = false,
                textError = false,
                error = null,
            )
        }
    }

    fun closeForm() {
        if (_uiState.value.saving) return
        savedStateHandle[FORM_VISIBLE_KEY] = false
        savedStateHandle[EDITING_KEY] = null
        clearFormKeys()
        _uiState.update {
            it.copy(
                formVisible = false,
                editingId = null,
                form = TemplateForm(),
                nameError = false,
                textError = false,
                error = null,
            )
        }
    }

    fun onFormChange(form: TemplateForm) {
        if (_uiState.value.saving) return
        persistForm(form)
        _uiState.update { it.copy(form = form, nameError = false, textError = false, error = null) }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving) return
        val form = current.form
        val nameMissing = form.name.trim().isEmpty()
        val textMissing = form.kind == TemplateKind.TEXT && form.text.trim().isEmpty()
        if (nameMissing || textMissing) {
            _uiState.update {
                it.copy(
                    nameError = nameMissing,
                    textError = textMissing,
                    error = ApiFailure.Validation(
                        if (nameMissing) {
                            "Ingresá un nombre para la plantilla."
                        } else {
                            "El texto es obligatorio para plantillas de texto."
                        },
                    ),
                )
            }
            return
        }
        val draft = TemplateDraft(
            name = form.name.trim(),
            description = form.description.trim().ifEmpty { null },
            kind = form.kind,
            text = form.text.trim().takeIf { it.isNotEmpty() && form.kind == TemplateKind.TEXT },
        )
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val editingId = current.editingId
            val result = if (editingId == null) {
                repository.create(draft)
            } else {
                repository.update(editingId, draft)
            }
            result
                .onSuccess {
                    savedStateHandle[FORM_VISIBLE_KEY] = false
                    savedStateHandle[EDITING_KEY] = null
                    clearFormKeys()
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            formVisible = false,
                            editingId = null,
                            form = TemplateForm(),
                            message = "Plantilla guardada.",
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun delete(template: Template) {
        if (!_uiState.value.canWrite) return
        _uiState.update { it.copy(error = null) }
        viewModelScope.launch {
            repository.delete(template.id)
                .onSuccess { _uiState.update { it.copy(message = "Plantilla eliminada.") } }
                .onFailure { failure -> _uiState.update { it.copy(error = failure as? ApiFailure) } }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun persistForm(form: TemplateForm) {
        savedStateHandle[FORM_NAME_KEY] = form.name
        savedStateHandle[FORM_DESC_KEY] = form.description
        savedStateHandle[FORM_KIND_KEY] = form.kind.wire
        savedStateHandle[FORM_TEXT_KEY] = form.text
    }

    private fun clearFormKeys() {
        savedStateHandle[FORM_NAME_KEY] = null
        savedStateHandle[FORM_DESC_KEY] = null
        savedStateHandle[FORM_KIND_KEY] = null
        savedStateHandle[FORM_TEXT_KEY] = null
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.DOCUMENT_WRITE)
    }

    companion object {
        private const val FORM_VISIBLE_KEY = "templates_form_visible"
        private const val EDITING_KEY = "templates_editing_id"
        private const val FORM_NAME_KEY = "templates_form_name"
        private const val FORM_DESC_KEY = "templates_form_desc"
        private const val FORM_KIND_KEY = "templates_form_kind"
        private const val FORM_TEXT_KEY = "templates_form_text"
    }
}
