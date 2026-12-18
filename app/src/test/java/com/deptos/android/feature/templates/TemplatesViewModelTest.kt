package com.deptos.android.feature.templates

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeTemplateRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TemplatesViewModelTest {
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
        repository: FakeTemplateRepository = FakeTemplateRepository(),
        state: SessionState = writerState(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = TemplatesViewModel(
        repository = repository,
        auth = FakeAuthGateway(initialState = state),
        savedStateHandle = handle,
    )

    private fun template(
        id: Int = 3,
        name: String = "Original",
        description: String? = "Descripción",
        kind: TemplateKind = TemplateKind.TEXT,
        text: String? = "Texto viejo",
    ) = Template(
        id = id,
        realmId = 10,
        name = name,
        description = description,
        kind = kind,
        text = text,
    )

    @Test
    fun `sin document_write las acciones de escritura son no-op`() = runTest {
        val existing = template()
        val repository = FakeTemplateRepository(listOf(existing))
        val vm = viewModel(
            repository = repository,
            state = SessionState.LoggedIn(collaboratorUser()),
        )

        assertFalse(vm.uiState.value.canWrite)

        vm.openCreateForm()
        vm.openEditForm(existing)
        vm.onFormChange(TemplateForm(name = "Contrato", kind = TemplateKind.TEXT, text = "Cuerpo"))
        vm.submit()
        vm.delete(existing)

        assertFalse(vm.uiState.value.formVisible)
        assertNull(vm.uiState.value.editingId)
        assertTrue(repository.created.isEmpty())
        assertTrue(repository.updated.isEmpty())
        assertTrue(repository.deleted.isEmpty())
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `rechaza nombre vacio y texto vacio en plantilla TEXT`() = runTest {
        val repository = FakeTemplateRepository()
        val vm = viewModel(repository = repository)
        vm.openCreateForm()

        vm.onFormChange(TemplateForm(name = "   ", kind = TemplateKind.TEXT, text = "Contenido"))
        vm.submit()
        assertTrue(vm.uiState.value.nameError)
        assertFalse(vm.uiState.value.textError)
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("nombre"))
        assertTrue(repository.created.isEmpty())

        vm.onFormChange(TemplateForm(name = "Contrato", kind = TemplateKind.TEXT, text = "   "))
        assertFalse(vm.uiState.value.nameError)
        vm.submit()
        assertFalse(vm.uiState.value.nameError)
        assertTrue(vm.uiState.value.textError)
        assertTrue(vm.uiState.value.error is ApiFailure.Validation)
        assertTrue((vm.uiState.value.error as ApiFailure.Validation).detail.orEmpty().contains("texto"))
        assertTrue(repository.created.isEmpty())
        assertFalse(vm.uiState.value.saving)
    }

    @Test
    fun `crea plantilla FILE_DESCRIPTOR sin texto y recorta campos`() = runTest {
        val repository = FakeTemplateRepository()
        val handle = SavedStateHandle()
        val vm = viewModel(repository = repository, handle = handle)
        vm.openCreateForm()
        vm.onFormChange(
            TemplateForm(
                name = "  Aviso  ",
                description = "  Descripción  ",
                kind = TemplateKind.FILE_DESCRIPTOR,
                text = "  ",
            ),
        )

        vm.submit()

        val draft = repository.created.single()
        assertEquals("Aviso", draft.name)
        assertEquals("Descripción", draft.description)
        assertEquals(TemplateKind.FILE_DESCRIPTOR, draft.kind)
        assertNull(draft.text)
        val state = vm.uiState.value
        assertFalse(state.saving)
        assertFalse(state.formVisible)
        assertEquals("Plantilla guardada.", state.message)
        assertNull(state.error)
        assertEquals(TemplateForm(), state.form)
        assertEquals(false, handle.get<Boolean>("templates_form_visible"))
        assertNull(handle.get<String>("templates_form_name"))
    }

    @Test
    fun `openEditForm y submit actualizan el id editado`() = runTest {
        val existing = template()
        val repository = FakeTemplateRepository(listOf(existing))
        val handle = SavedStateHandle()
        val vm = viewModel(repository = repository, handle = handle)

        vm.openEditForm(existing)

        val editing = vm.uiState.value
        assertTrue(editing.formVisible)
        assertEquals(3, editing.editingId)
        assertEquals("Original", editing.form.name)
        assertEquals("Descripción", editing.form.description)
        assertEquals("Texto viejo", editing.form.text)
        assertEquals(3, handle.get<Int>("templates_editing_id"))

        vm.onFormChange(
            TemplateForm(
                name = "  Editada  ",
                description = "  Nueva  ",
                kind = TemplateKind.TEXT,
                text = "  Nuevo texto  ",
            ),
        )
        vm.submit()

        val updated = repository.updated.single()
        assertEquals(3, updated.first)
        assertEquals("Editada", updated.second.name)
        assertEquals("Nueva", updated.second.description)
        assertEquals("Nuevo texto", updated.second.text)
        assertTrue(repository.created.isEmpty())
        val state = vm.uiState.value
        assertFalse(state.formVisible)
        assertNull(state.editingId)
        assertEquals("Plantilla guardada.", state.message)
        assertNull(handle.get<Int>("templates_editing_id"))
        assertNull(handle.get<String>("templates_form_name"))
    }

    @Test
    fun `closeForm no cierra mientras guarda`() = runTest {
        val repository = FakeTemplateRepository()
        val gate = CompletableDeferred<Unit>()
        repository.createGate = gate
        val handle = SavedStateHandle()
        val vm = viewModel(repository = repository, handle = handle)
        vm.openCreateForm()
        vm.onFormChange(TemplateForm(name = "Contrato", kind = TemplateKind.TEXT, text = "Cuerpo"))

        vm.submit()
        assertTrue(vm.uiState.value.saving)
        assertEquals(1, repository.created.size)

        vm.closeForm()
        vm.onFormChange(TemplateForm(name = "Otro", kind = TemplateKind.TEXT, text = "Otro"))

        assertTrue(vm.uiState.value.formVisible)
        assertEquals("Contrato", vm.uiState.value.form.name)
        assertEquals(true, handle.get<Boolean>("templates_form_visible"))

        gate.complete(Unit)

        assertFalse(vm.uiState.value.saving)
        assertFalse(vm.uiState.value.formVisible)
        assertEquals("Plantilla guardada.", vm.uiState.value.message)
    }

    @Test
    fun `doble submit no duplica la creacion`() = runTest {
        val repository = FakeTemplateRepository()
        val gate = CompletableDeferred<Unit>()
        repository.createGate = gate
        val vm = viewModel(repository = repository)
        vm.openCreateForm()
        vm.onFormChange(TemplateForm(name = "Contrato", kind = TemplateKind.TEXT, text = "Cuerpo"))

        vm.submit()
        vm.submit()

        assertEquals(1, repository.created.size)
        assertTrue(vm.uiState.value.saving)

        gate.complete(Unit)

        assertFalse(vm.uiState.value.saving)
        assertEquals(1, repository.created.size)
        assertFalse(vm.uiState.value.formVisible)
    }

    @Test
    fun `error de refresh conserva la lista cacheada`() = runTest {
        val cached = listOf(template(id = 1, name = "Contrato"), template(id = 2, name = "Aviso"))
        val repository = FakeTemplateRepository(cached)
        repository.refreshResult = Result.failure(ApiFailure.Server(503, "Sin red"))
        val vm = viewModel(repository = repository)

        val state = vm.uiState.value
        assertEquals(listOf(1, 2), state.templates.map { it.id }.sorted())
        assertEquals("Sin red", (state.error as ApiFailure.Server).detail)
        assertFalse(state.refreshing)
        assertFalse(state.loading)
    }

    @Test
    fun `fallo al actualizar conserva formulario e id de edicion`() = runTest {
        val existing = template()
        val repository = FakeTemplateRepository(listOf(existing))
        repository.updateResult = Result.failure(ApiFailure.Conflict("Cambió en el servidor"))
        val vm = viewModel(repository = repository)
        vm.openEditForm(existing)
        vm.onFormChange(TemplateForm(name = "Editada", kind = TemplateKind.TEXT, text = "Nuevo"))

        vm.submit()

        assertFalse(vm.uiState.value.saving)
        assertTrue(vm.uiState.value.formVisible)
        assertEquals(3, vm.uiState.value.editingId)
        assertEquals("Editada", vm.uiState.value.form.name)
        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Conflict)
        assertEquals("Cambió en el servidor", (error as ApiFailure.Conflict).detail)
    }

    @Test
    fun `SavedStateHandle restaura el formulario y lo limpia al cerrar`() = runTest {
        val handle = SavedStateHandle(
            mapOf(
                "templates_form_visible" to true,
                "templates_editing_id" to 3,
                "templates_form_name" to "Contrato",
                "templates_form_desc" to "Descripción",
                "templates_form_kind" to "file_descriptor",
                "templates_form_text" to "Cuerpo",
            ),
        )
        val vm = viewModel(handle = handle)

        val state = vm.uiState.value
        assertTrue(state.formVisible)
        assertEquals(3, state.editingId)
        assertEquals("Contrato", state.form.name)
        assertEquals("Descripción", state.form.description)
        assertEquals(TemplateKind.FILE_DESCRIPTOR, state.form.kind)
        assertEquals("Cuerpo", state.form.text)

        vm.onFormChange(TemplateForm(name = "Nuevo", kind = TemplateKind.TEXT, text = "Texto"))
        assertEquals("Nuevo", handle.get<String>("templates_form_name"))
        assertEquals("text", handle.get<String>("templates_form_kind"))
        assertEquals("Texto", handle.get<String>("templates_form_text"))

        vm.closeForm()

        assertFalse(vm.uiState.value.formVisible)
        assertNull(vm.uiState.value.editingId)
        assertEquals(TemplateForm(), vm.uiState.value.form)
        assertEquals(false, handle.get<Boolean>("templates_form_visible"))
        assertNull(handle.get<Int>("templates_editing_id"))
        assertNull(handle.get<String>("templates_form_name"))
        assertNull(handle.get<String>("templates_form_desc"))
        assertNull(handle.get<String>("templates_form_kind"))
        assertNull(handle.get<String>("templates_form_text"))
    }
}
