package com.deptos.android.feature.documents

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.files.DocumentFiles
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentDraft
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailSendRequest
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.repository.DocumentRepository
import com.deptos.android.domain.repository.EmailRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DocumentForm(
    val name: String = "",
    val kind: DocumentKind = DocumentKind.TEXT,
    val text: String = "",
    val expiryDate: String = "",
    val pickedUri: Uri? = null,
    val pickedUriName: String? = null,
)

data class DocumentEmailForm(
    val toEmail: String = "",
    val subject: String = "",
    val body: String = "",
    val kind: EmailKind = EmailKind.RENT_NOTICE,
)

data class DocumentsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val documents: List<Document> = emptyList(),
    val tenantServerId: Int? = null,
    val tenantName: String? = null,
    val query: String = "",
    val kindFilter: DocumentKind? = null,
    val canWrite: Boolean = false,
    val saving: Boolean = false,
    val error: ApiFailure? = null,
    val message: String? = null,
    val createVisible: Boolean = false,
    val form: DocumentForm = DocumentForm(),
    val emailVisible: Boolean = false,
    val emailDocument: Document? = null,
    val emailForm: DocumentEmailForm = DocumentEmailForm(),
    val emailSending: Boolean = false,
    val pendingOpen: File? = null,
    val pendingShare: File? = null,
)

private data class DocumentQuery(
    val tenantId: Int?,
    val kind: DocumentKind?,
    val query: String,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DocumentsViewModel @Inject constructor(
    private val repository: DocumentRepository,
    private val emailRepository: EmailRepository,
    private val auth: AuthGateway,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val queryFlow = MutableStateFlow(DocumentQuery(null, null, ""))
    private val _uiState = MutableStateFlow(
        DocumentsUiState(
            canWrite = canWrite(auth.state.value),
            createVisible = savedStateHandle.get<Boolean>(CREATE_VISIBLE_KEY) == true,
            form = DocumentForm(
                name = savedStateHandle[FORM_NAME_KEY] ?: "",
                kind = DocumentKind.fromWire(savedStateHandle[FORM_KIND_KEY]),
                text = savedStateHandle[FORM_TEXT_KEY] ?: "",
                expiryDate = savedStateHandle[FORM_EXPIRY_KEY] ?: "",
            ),
        ),
    )
    val uiState: StateFlow<DocumentsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.state.collect { state ->
                _uiState.update { it.copy(canWrite = canWrite(state)) }
            }
        }
        viewModelScope.launch {
            queryFlow
                .flatMapLatest { query ->
                    repository.observeDocuments(
                        tenantId = query.tenantId,
                        kind = query.kind,
                        query = query.query,
                    )
                }
                .collect { documents ->
                    _uiState.update { it.copy(documents = documents, loading = false) }
                }
        }
        refresh()
    }

    fun setTenant(serverId: Int?, name: String?) {
        if (_uiState.value.tenantServerId == serverId && _uiState.value.tenantName == name) return
        _uiState.update { it.copy(tenantServerId = serverId, tenantName = name) }
        pushQuery()
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
        pushQuery()
    }

    fun onKindFilterChange(kind: DocumentKind?) {
        _uiState.update { it.copy(kindFilter = kind) }
        pushQuery()
    }

    fun refresh() {
        val current = _uiState.value
        if (current.refreshing) return
        _uiState.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            repository.refresh(tenantId = _uiState.value.tenantServerId)
                .onSuccess { _uiState.update { it.copy(refreshing = false) } }
                .onFailure { failure ->
                    _uiState.update { it.copy(refreshing = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun openCreateForm() {
        if (!_uiState.value.canWrite) return
        savedStateHandle[CREATE_VISIBLE_KEY] = true
        _uiState.update {
            it.copy(createVisible = true, form = DocumentForm(), error = null, message = null)
        }
    }

    fun closeCreateForm() {
        if (_uiState.value.saving) return
        savedStateHandle[CREATE_VISIBLE_KEY] = false
        clearFormKeys()
        _uiState.update { it.copy(createVisible = false, form = DocumentForm(), error = null) }
    }

    fun onFormChange(form: DocumentForm) {
        if (_uiState.value.saving) return
        savedStateHandle[FORM_NAME_KEY] = form.name
        savedStateHandle[FORM_KIND_KEY] = form.kind.wire
        savedStateHandle[FORM_TEXT_KEY] = form.text
        savedStateHandle[FORM_EXPIRY_KEY] = form.expiryDate
        _uiState.update { it.copy(form = form, error = null) }
    }

    fun onFilePicked(uri: Uri, displayName: String) {
        val current = _uiState.value
        val form = current.form
        _uiState.update {
            it.copy(
                form = form.copy(
                    pickedUri = uri,
                    pickedUriName = displayName,
                    name = form.name.ifBlank { displayName },
                ),
                error = null,
            )
        }
    }

    fun submit() {
        val current = _uiState.value
        if (!current.canWrite || current.saving) return
        val form = current.form
        val name = form.name.trim()
        if (name.isBlank()) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Ingresá un nombre para el documento.")) }
            return
        }
        val expiry = form.expiryDate.trim()
        if (expiry.isNotEmpty() && !DATE_REGEX.matches(expiry)) {
            _uiState.update { it.copy(error = ApiFailure.Validation("La fecha de vencimiento debe ser YYYY-MM-DD.")) }
            return
        }
        if (form.kind == DocumentKind.FILE && form.pickedUri == null) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Elegí un archivo para subir.")) }
            return
        }
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = if (form.kind == DocumentKind.TEXT) {
                repository.createText(
                    DocumentDraft(
                        name = name,
                        tenantId = _uiState.value.tenantServerId,
                        kind = DocumentKind.TEXT,
                        text = form.text.trim().ifEmpty { null },
                        expiryDate = expiry,
                    ),
                )
            } else {
                repository.uploadFile(
                    uri = form.pickedUri!!,
                    name = name,
                    tenantId = _uiState.value.tenantServerId,
                    expiryDate = expiry.ifEmpty { null },
                )
            }
            result
                .onSuccess {
                    savedStateHandle[CREATE_VISIBLE_KEY] = false
                    clearFormKeys()
                    _uiState.update { state ->
                        state.copy(
                            saving = false,
                            createVisible = false,
                            form = DocumentForm(),
                            message = "Documento guardado.",
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(saving = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun openDocument(document: Document) {
        if (document.kind != DocumentKind.FILE) return
        val file = repository.localFile(document)
        if (file.isFile) {
            _uiState.update { it.copy(pendingOpen = file, error = null) }
            return
        }
        downloadThen(document) { downloaded ->
            _uiState.update { it.copy(pendingOpen = downloaded) }
        }
    }

    fun shareDocument(document: Document) {
        if (document.kind != DocumentKind.FILE) return
        val file = repository.localFile(document)
        if (file.isFile) {
            _uiState.update { it.copy(pendingShare = file, error = null) }
            return
        }
        downloadThen(document) { downloaded ->
            _uiState.update { it.copy(pendingShare = downloaded) }
        }
    }

    fun consumePendingFile() {
        _uiState.update { it.copy(pendingOpen = null, pendingShare = null) }
    }

    private fun downloadThen(document: Document, onReady: (File) -> Unit) {
        _uiState.update { it.copy(error = null, message = "Descargando…") }
        viewModelScope.launch {
            repository.download(document)
                .onSuccess { file ->
                    _uiState.update { it.copy(message = null) }
                    onReady(file)
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(message = null, error = failure as? ApiFailure) }
                }
        }
    }

    fun delete(document: Document) {
        if (!_uiState.value.canWrite) return
        _uiState.update { it.copy(error = null) }
        viewModelScope.launch {
            repository.delete(document.id)
                .onSuccess { _uiState.update { it.copy(message = "Documento eliminado.") } }
                .onFailure { failure -> _uiState.update { it.copy(error = failure as? ApiFailure) } }
        }
    }

    fun openEmailDialog(document: Document) {
        if (!_uiState.value.canWrite) return
        _uiState.update {
            it.copy(
                emailVisible = true,
                emailDocument = document,
                emailForm = DocumentEmailForm(
                    toEmail = "",
                    subject = "Documento: ${document.name}",
                    body = "Adjuntamos el documento ${document.name} del inquilino.",
                ),
                error = null,
            )
        }
    }

    fun closeEmailDialog() {
        if (_uiState.value.emailSending) return
        _uiState.update { it.copy(emailVisible = false, emailDocument = null) }
    }

    fun onEmailFormChange(form: DocumentEmailForm) {
        if (_uiState.value.emailSending) return
        _uiState.update { it.copy(emailForm = form, error = null) }
    }

    fun submitEmail() {
        val current = _uiState.value
        val document = current.emailDocument ?: return
        if (!current.canWrite || current.emailSending) return
        val form = current.emailForm
        if (!EMAIL_REGEX.matches(form.toEmail.trim())) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Ingresá un correo destinatario válido.")) }
            return
        }
        if (form.subject.trim().isEmpty() || form.body.trim().isEmpty()) {
            _uiState.update { it.copy(error = ApiFailure.Validation("Asunto y mensaje son obligatorios.")) }
            return
        }
        _uiState.update { it.copy(emailSending = true, error = null) }
        viewModelScope.launch {
            emailRepository.send(
                EmailSendRequest(
                    tenantId = document.tenantId,
                    toEmail = form.toEmail.trim(),
                    subject = form.subject.trim(),
                    body = form.body,
                    documentId = document.id,
                    kind = form.kind,
                ),
            )
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            emailSending = false,
                            emailVisible = false,
                            emailDocument = null,
                            message = "Correo enviado.",
                        )
                    }
                }
                .onFailure { failure ->
                    _uiState.update { it.copy(emailSending = false, error = failure as? ApiFailure) }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun pushQuery() {
        val state = _uiState.value
        queryFlow.value = DocumentQuery(state.tenantServerId, state.kindFilter, state.query)
    }

    private fun clearFormKeys() {
        savedStateHandle[FORM_NAME_KEY] = null
        savedStateHandle[FORM_KIND_KEY] = null
        savedStateHandle[FORM_TEXT_KEY] = null
        savedStateHandle[FORM_EXPIRY_KEY] = null
    }

    private fun canWrite(state: SessionState): Boolean {
        val user = (state as? SessionState.LoggedIn)?.user ?: return false
        return user.hasPermission(Permissions.DOCUMENT_WRITE)
    }

    companion object {
        private const val CREATE_VISIBLE_KEY = "documents_create_visible"
        private const val FORM_NAME_KEY = "documents_form_name"
        private const val FORM_KIND_KEY = "documents_form_kind"
        private const val FORM_TEXT_KEY = "documents_form_text"
        private const val FORM_EXPIRY_KEY = "documents_form_expiry"
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
