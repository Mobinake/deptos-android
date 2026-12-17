package com.deptos.android.feature.documents

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.Permissions
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeDocumentRepository
import com.deptos.android.testing.FakeEmailRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun writerState() = SessionState.LoggedIn(
        ownerUser(permissions = setOf(Permissions.DOCUMENT_VIEW, Permissions.DOCUMENT_WRITE)),
    )

    private fun viewModel(
        documents: FakeDocumentRepository = FakeDocumentRepository(),
        emails: FakeEmailRepository = FakeEmailRepository(),
        state: SessionState = writerState(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = DocumentsViewModel(
        repository = documents,
        emailRepository = emails,
        auth = FakeAuthGateway(initialState = state),
        savedStateHandle = handle,
    )

    private fun document(
        id: Int = 4,
        tenantId: Int? = 21,
        name: String = "Contrato.pdf",
        kind: DocumentKind = DocumentKind.FILE,
    ) = Document(id = id, realmId = 10, tenantId = tenantId, name = name, kind = kind)

    @Test
    fun `sin document_write las acciones de escritura son no-op`() = runTest {
        val documents = FakeDocumentRepository(listOf(document()))
        val emails = FakeEmailRepository()
        val vm = viewModel(
            documents = documents,
            emails = emails,
            state = SessionState.LoggedIn(collaboratorUser()),
        )
        val existing = document()

        assertFalse(vm.uiState.value.canWrite)

        vm.openCreateForm()
        vm.submit()
        vm.delete(existing)
        vm.openEmailDialog(existing)

        assertFalse(vm.uiState.value.createVisible)
        assertFalse(vm.uiState.value.emailVisible)
        assertNull(vm.uiState.value.emailDocument)
        assertNull(vm.uiState.value.error)
        assertTrue(documents.createdText.isEmpty())
        assertTrue(documents.deleted.isEmpty())
        assertTrue(emails.sent.isEmpty())
    }

    @Test
    fun `canWrite reacciona al cambio de permisos de la sesion`() = runTest {
        val auth = FakeAuthGateway(
            initialState = SessionState.LoggedIn(collaboratorUser()),
        )
        val vm = DocumentsViewModel(
            repository = FakeDocumentRepository(),
            emailRepository = FakeEmailRepository(),
            auth = auth,
            savedStateHandle = SavedStateHandle(),
        )
        assertFalse(vm.uiState.value.canWrite)

        auth.setState(writerState())

        assertTrue(vm.uiState.value.canWrite)
    }

    @Test
    fun `valida nombre vacio fecha invalida y archivo sin uri`() = runTest {
        val documents = FakeDocumentRepository()
        val vm = viewModel(documents = documents)
        vm.openCreateForm()

        vm.submit()
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("nombre"))
        assertTrue(documents.createdText.isEmpty())

        vm.onFormChange(DocumentForm(name = "Acta", kind = DocumentKind.TEXT, expiryDate = "17/12/2026"))
        vm.submit()
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("YYYY-MM-DD"))
        assertTrue(documents.createdText.isEmpty())

        vm.onFormChange(DocumentForm(name = "Adjunto", kind = DocumentKind.FILE, pickedUri = null))
        vm.submit()
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("archivo"))
        assertTrue(documents.uploads.isEmpty())
        assertFalse(vm.uiState.value.saving)
    }

    @Test
    fun `guardar texto usa tenant recorta campos y limpia SavedStateHandle`() = runTest {
        val documents = FakeDocumentRepository()
        val handle = SavedStateHandle()
        val vm = viewModel(documents = documents, handle = handle)
        vm.setTenant(21, "Ana")
        vm.openCreateForm()
        vm.onFormChange(
            DocumentForm(
                name = "  Acta  ",
                kind = DocumentKind.TEXT,
                text = "  Hola  ",
                expiryDate = " 2027-01-01 ",
            ),
        )

        assertEquals("  Acta  ", handle.get<String>("documents_form_name"))
        assertEquals("text", handle.get<String>("documents_form_kind"))
        assertEquals("  Hola  ", handle.get<String>("documents_form_text"))
        assertEquals(" 2027-01-01 ", handle.get<String>("documents_form_expiry"))

        vm.submit()

        val draft = documents.createdText.single()
        assertEquals("Acta", draft.name)
        assertEquals(21, draft.tenantId)
        assertEquals(DocumentKind.TEXT, draft.kind)
        assertEquals("Hola", draft.text)
        assertEquals("2027-01-01", draft.expiryDate)
        val state = vm.uiState.value
        assertFalse(state.saving)
        assertFalse(state.createVisible)
        assertEquals("Documento guardado.", state.message)
        assertNull(state.error)
        assertEquals(DocumentForm(), state.form)
        assertEquals(false, handle.get<Boolean>("documents_create_visible"))
        assertNull(handle.get<String>("documents_form_name"))
        assertNull(handle.get<String>("documents_form_kind"))
        assertNull(handle.get<String>("documents_form_text"))
        assertNull(handle.get<String>("documents_form_expiry"))
    }

    @Test
    fun `error del repositorio queda expuesto y permite reintentar`() = runTest {
        val documents = FakeDocumentRepository()
        documents.createResult = Result.failure(ApiFailure.Server(500, "No se pudo guardar"))
        val vm = viewModel(documents = documents)
        vm.openCreateForm()
        vm.onFormChange(DocumentForm(name = "Acta", kind = DocumentKind.TEXT, text = "Hola"))

        vm.submit()

        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Server)
        assertEquals("No se pudo guardar", (error as ApiFailure.Server).detail)
        assertFalse(vm.uiState.value.saving)
        assertTrue(vm.uiState.value.createVisible)
        assertEquals("Acta", vm.uiState.value.form.name)

        documents.createResult = null
        vm.submit()

        assertEquals(2, documents.createdText.size)
        assertNull(vm.uiState.value.error)
        assertFalse(vm.uiState.value.createVisible)
        assertEquals("Documento guardado.", vm.uiState.value.message)
    }

    @Test
    fun `delete exitoso muestra mensaje y fallo expone error`() = runTest {
        val doc = document()
        val documents = FakeDocumentRepository(listOf(doc))
        val vm = viewModel(documents = documents)

        vm.delete(doc)
        assertEquals(listOf(doc.id), documents.deleted)
        assertEquals("Documento eliminado.", vm.uiState.value.message)

        documents.deleteResult = Result.failure(ApiFailure.NotFound("No existe"))
        vm.delete(doc)
        assertTrue(vm.uiState.value.error is ApiFailure.NotFound)
        assertEquals("No existe", (vm.uiState.value.error as ApiFailure.NotFound).detail)
    }

    @Test
    fun `descarga fallida no deja pendingOpen ni pendingShare`() = runTest {
        val doc = document(name = "doc-" + UUID.randomUUID().toString().take(8) + ".pdf")
        val documents = FakeDocumentRepository(listOf(doc))
        documents.downloadResult = Result.failure(ApiFailure.NotFound("No está"))
        val vm = viewModel(documents = documents)

        vm.openDocument(doc)

        assertEquals(listOf(4), documents.downloads)
        assertNull(vm.uiState.value.pendingOpen)
        assertNull(vm.uiState.value.pendingShare)
        assertTrue(vm.uiState.value.error is ApiFailure.NotFound)
        assertNull(vm.uiState.value.message)

        vm.shareDocument(doc)

        assertEquals(listOf(4, 4), documents.downloads)
        assertNull(vm.uiState.value.pendingOpen)
        assertNull(vm.uiState.value.pendingShare)
        assertTrue(vm.uiState.value.error is ApiFailure.NotFound)
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `submitEmail valida destinatario asunto y cuerpo`() = runTest {
        val doc = document(id = 7, tenantId = 21, name = "Contrato.pdf")
        val documents = FakeDocumentRepository(listOf(doc))
        val emails = FakeEmailRepository()
        val vm = viewModel(documents = documents, emails = emails)
        vm.openEmailDialog(doc)

        assertTrue(vm.uiState.value.emailVisible)
        assertEquals(doc, vm.uiState.value.emailDocument)
        assertEquals("Documento: Contrato.pdf", vm.uiState.value.emailForm.subject)

        vm.onEmailFormChange(DocumentEmailForm(toEmail = "invalido", subject = "Asunto", body = "Cuerpo"))
        vm.submitEmail()
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("correo"))
        assertTrue(emails.sent.isEmpty())

        vm.onEmailFormChange(DocumentEmailForm(toEmail = "ana@example.com", subject = "  ", body = "Cuerpo"))
        vm.submitEmail()
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("Asunto"))
        assertTrue(emails.sent.isEmpty())
        assertFalse(vm.uiState.value.emailSending)
    }

    @Test
    fun `submitEmail propaga tenant documento y kind y cierra el dialogo`() = runTest {
        val doc = document(id = 7, tenantId = 21, name = "Contrato.pdf")
        val documents = FakeDocumentRepository(listOf(doc))
        val emails = FakeEmailRepository()
        val vm = viewModel(documents = documents, emails = emails)
        vm.openEmailDialog(doc)
        vm.onEmailFormChange(
            DocumentEmailForm(
                toEmail = " ana@example.com ",
                subject = " Asunto ",
                body = "Cuerpo del correo",
                kind = EmailKind.RECEIPT,
            ),
        )

        vm.submitEmail()

        val sent = emails.sent.single()
        assertEquals(21, sent.tenantId)
        assertEquals("ana@example.com", sent.toEmail)
        assertEquals("Asunto", sent.subject)
        assertEquals("Cuerpo del correo", sent.body)
        assertEquals(7, sent.documentId)
        assertEquals(EmailKind.RECEIPT, sent.kind)
        assertNull(sent.templateId)
        val state = vm.uiState.value
        assertFalse(state.emailSending)
        assertFalse(state.emailVisible)
        assertNull(state.emailDocument)
        assertEquals("Correo enviado.", state.message)
        assertNull(state.error)
    }

    @Test
    fun `error al enviar correo conserva dialogo y formulario`() = runTest {
        val doc = document(id = 7, tenantId = 21, name = "Contrato.pdf")
        val documents = FakeDocumentRepository(listOf(doc))
        val emails = FakeEmailRepository()
        emails.sendResult = Result.failure(ApiFailure.Server(503, "SMTP caído"))
        val vm = viewModel(documents = documents, emails = emails)
        vm.openEmailDialog(doc)
        val form = DocumentEmailForm(
            toEmail = "ana@example.com",
            subject = "Asunto",
            body = "Cuerpo",
            kind = EmailKind.RENT_NOTICE,
        )
        vm.onEmailFormChange(form)

        vm.submitEmail()

        assertFalse(vm.uiState.value.emailSending)
        assertTrue(vm.uiState.value.emailVisible)
        assertEquals(doc, vm.uiState.value.emailDocument)
        assertEquals(form, vm.uiState.value.emailForm)
        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Server)
        assertEquals("SMTP caído", (error as ApiFailure.Server).detail)
    }

    @Test
    fun `guard de concurrencia evita doble guardado y cierre durante el envio`() = runTest {
        val documents = FakeDocumentRepository()
        val gate = CompletableDeferred<Unit>()
        documents.createGate = gate
        val handle = SavedStateHandle()
        val vm = viewModel(documents = documents, handle = handle)
        vm.openCreateForm()
        vm.onFormChange(DocumentForm(name = "Acta", kind = DocumentKind.TEXT, text = "Hola"))

        vm.submit()
        assertTrue(vm.uiState.value.saving)
        assertEquals(1, documents.createdText.size)

        vm.submit()
        vm.onFormChange(DocumentForm(name = "Otro", kind = DocumentKind.TEXT, text = "Otro"))
        vm.closeCreateForm()

        assertEquals(1, documents.createdText.size)
        assertEquals("Acta", vm.uiState.value.form.name)
        assertTrue(vm.uiState.value.createVisible)
        assertEquals(true, handle.get<Boolean>("documents_create_visible"))

        gate.complete(Unit)

        assertFalse(vm.uiState.value.saving)
        assertFalse(vm.uiState.value.createVisible)
        assertEquals("Documento guardado.", vm.uiState.value.message)
        assertEquals(1, documents.createdText.size)
    }

    @Test
    fun `guard de concurrencia evita doble envio de correo`() = runTest {
        val doc = document(id = 7, tenantId = 21, name = "Contrato.pdf")
        val documents = FakeDocumentRepository(listOf(doc))
        val emails = FakeEmailRepository()
        val gate = CompletableDeferred<Unit>()
        emails.sendGate = gate
        val vm = viewModel(documents = documents, emails = emails)
        vm.openEmailDialog(doc)
        vm.onEmailFormChange(DocumentEmailForm(toEmail = "ana@example.com", subject = "Asunto", body = "Cuerpo"))

        vm.submitEmail()
        assertTrue(vm.uiState.value.emailSending)
        assertEquals(1, emails.sent.size)

        vm.submitEmail()
        vm.onEmailFormChange(DocumentEmailForm(toEmail = "otro@example.com", subject = "Otro", body = "Otro"))
        vm.closeEmailDialog()

        assertEquals(1, emails.sent.size)
        assertEquals("ana@example.com", vm.uiState.value.emailForm.toEmail)
        assertTrue(vm.uiState.value.emailVisible)
        assertEquals(doc, vm.uiState.value.emailDocument)

        gate.complete(Unit)

        assertFalse(vm.uiState.value.emailSending)
        assertFalse(vm.uiState.value.emailVisible)
        assertNull(vm.uiState.value.emailDocument)
        assertEquals("Correo enviado.", vm.uiState.value.message)
        assertEquals(1, emails.sent.size)
    }

    @Test
    fun `SavedStateHandle restaura el formulario y se limpia al cerrar`() = runTest {
        val handle = SavedStateHandle(
            mapOf(
                "documents_create_visible" to true,
                "documents_form_name" to "Acta",
                "documents_form_kind" to "file",
                "documents_form_text" to "Cuerpo",
                "documents_form_expiry" to "2027-01-01",
            ),
        )
        val vm = viewModel(handle = handle)

        val state = vm.uiState.value
        assertTrue(state.createVisible)
        assertEquals("Acta", state.form.name)
        assertEquals(DocumentKind.FILE, state.form.kind)
        assertEquals("Cuerpo", state.form.text)
        assertEquals("2027-01-01", state.form.expiryDate)

        vm.closeCreateForm()

        assertFalse(vm.uiState.value.createVisible)
        assertEquals(DocumentForm(), vm.uiState.value.form)
        assertEquals(false, handle.get<Boolean>("documents_create_visible"))
        assertNull(handle.get<String>("documents_form_name"))
        assertNull(handle.get<String>("documents_form_kind"))
        assertNull(handle.get<String>("documents_form_text"))
        assertNull(handle.get<String>("documents_form_expiry"))
    }

    @Test
    fun `cambio de tenant filtra documentos y refresh usa el tenant activo`() = runTest {
        val documents = FakeDocumentRepository(
            listOf(
                document(id = 1, tenantId = 21, name = "De Ana", kind = DocumentKind.TEXT),
                document(id = 2, tenantId = 22, name = "De Luis", kind = DocumentKind.TEXT),
            ),
        )
        val vm = viewModel(documents = documents)
        assertEquals(2, vm.uiState.value.documents.size)
        assertEquals(Triple<Int?, DocumentKind?, String>(null, null, ""), documents.observedQueries.first())

        vm.setTenant(21, "Ana")

        assertEquals(21, vm.uiState.value.tenantServerId)
        assertEquals("Ana", vm.uiState.value.tenantName)
        assertEquals(listOf(1), vm.uiState.value.documents.map { it.id })
        assertEquals(21, documents.observedQueries.last().first)

        val observedCount = documents.observedQueries.size
        vm.setTenant(21, "Ana")
        assertEquals(observedCount, documents.observedQueries.size)

        vm.onKindFilterChange(DocumentKind.FILE)
        vm.onQueryChange("De")
        assertEquals(DocumentKind.FILE, documents.observedQueries.last().second)
        assertEquals("De", documents.observedQueries.last().third)

        vm.refresh()
        assertEquals(listOf(null, 21), documents.refreshCalls)
    }

    @Test
    fun `error de refresh conserva los documentos cacheados`() = runTest {
        val cached = document(id = 1, tenantId = 21, name = "Cacheado", kind = DocumentKind.TEXT)
        val documents = FakeDocumentRepository(listOf(cached))
        documents.refreshResult = Result.failure(ApiFailure.Server(503, "Sin red"))
        val vm = viewModel(documents = documents)

        val state = vm.uiState.value
        assertEquals(listOf(cached.id), state.documents.map { it.id })
        assertEquals("Sin red", (state.error as ApiFailure.Server).detail)
        assertFalse(state.refreshing)
        assertFalse(state.loading)
        assertNotNull(state.documents.firstOrNull())
    }
}
