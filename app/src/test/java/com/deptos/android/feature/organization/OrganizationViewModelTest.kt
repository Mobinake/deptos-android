package com.deptos.android.feature.organization

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.TestData
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
class OrganizationViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        repository: FakeRealmRepository = FakeRealmRepository(),
        role: SessionState = SessionState.LoggedIn(ownerUser()),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = OrganizationViewModel(
        realmRepository = repository,
        auth = FakeAuthGateway(initialState = role),
        json = testJson,
        savedStateHandle = handle,
    )

    @Test
    fun `carga el formulario desde el repositorio`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(organization = sampleOrganization(city = "Encarnación"))
        val viewModel = viewModel(repository)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertEquals(1, repository.refreshCalls)
        assertEquals("Encarnación", state.form.city)
        assertTrue(state.canEdit)
    }

    @Test
    fun `el owner guarda el patch con los datos del formulario`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.onFormChange(
            viewModel.uiState.value.form.copy(
                name = "Nueva Org",
                bankName = "Banco X",
                legalStructure = "SRL",
                bankIban = "PY11TEST",
            ),
        )
        viewModel.submit()
        advanceUntilIdle()

        val patch = repository.updatePatches.single()
        assertEquals("Nueva Org", patch.name)
        assertEquals("Banco X", patch.bankInfo?.name)
        assertEquals("SRL", patch.companyInfo?.legalStructure)
        assertEquals("PY11TEST", patch.bankInfo?.iban)
        assertEquals(TestData.email, patch.contact?.email)
        assertTrue(viewModel.uiState.value.saved)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `el colaborador no puede editar ni guardar`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))
        advanceUntilIdle()

        viewModel.onFormChange(viewModel.uiState.value.form.copy(name = "Intento"))
        viewModel.submit()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.canEdit)
        assertTrue(repository.updatePatches.isEmpty())
    }

    @Test
    fun `submit se rechaza mientras carga`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)

        assertTrue(viewModel.uiState.value.loading)
        viewModel.submit()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.canEdit)
        assertTrue(repository.updatePatches.isEmpty())
    }

    @Test
    fun `el formulario editado sobrevive a process death sin ser pisado por la carga`() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val repository = FakeRealmRepository(organization = sampleOrganization(city = "Asunción"))
        val first = viewModel(repository, handle = handle)
        advanceUntilIdle()
        first.onFormChange(first.uiState.value.form.copy(city = "Villarrica"))

        val recreated = viewModel(repository, handle = handle)
        advanceUntilIdle()

        assertEquals("Villarrica", recreated.uiState.value.form.city)
    }

    @Test
    fun `un error de validacion del servidor queda en el estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            updateResult = Result.failure(ApiFailure.Validation("El nombre es obligatorio", "REALM_NAME_REQUIRED")),
        )
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.submit()
        advanceUntilIdle()

        val error = viewModel.uiState.value.error
        assertTrue(error is ApiFailure.Validation)
        assertFalse(viewModel.uiState.value.saved)
    }

    @Test
    fun `el patch envia moneda locale y zona horaria`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.onFormChange(
            viewModel.uiState.value.form.copy(currency = "USD", currencySymbol = "\$", locale = "es-PY"),
        )
        viewModel.submit()
        advanceUntilIdle()

        val patch = repository.updatePatches.single()
        assertEquals("USD", patch.currency)
        assertEquals("\$", patch.currencySymbol)
        assertEquals("es-PY", patch.locale)
        assertEquals("America/Asuncion", patch.timezone)
    }

    @Test
    fun `carga y guarda logo y pie de documento`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            organization = sampleOrganization().copy(
                logoUrl = "https://cdn.deptos.test/logo.png",
                documentFooter = "Pie original",
            ),
        )
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        assertEquals("https://cdn.deptos.test/logo.png", viewModel.uiState.value.form.logoUrl)
        assertEquals("Pie original", viewModel.uiState.value.form.documentFooter)

        viewModel.onFormChange(
            viewModel.uiState.value.form.copy(
                logoUrl = " https://cdn.deptos.test/nuevo.png ",
                documentFooter = " Pie nuevo ",
            ),
        )
        viewModel.submit()
        advanceUntilIdle()

        val patch = repository.updatePatches.single()
        assertEquals("https://cdn.deptos.test/nuevo.png", patch.logoUrl)
        assertEquals("Pie nuevo", patch.documentFooter)
    }

    @Test
    fun `hasChanges sigue el estado sucio y discardChanges restaura el ultimo formulario guardado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(organization = sampleOrganization(city = "Asunción"))
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.hasChanges)

        viewModel.onFormChange(viewModel.uiState.value.form.copy(city = "Encarnación"))
        assertTrue(viewModel.uiState.value.hasChanges)

        viewModel.discardChanges()
        assertFalse(viewModel.uiState.value.hasChanges)
        assertEquals("Asunción", viewModel.uiState.value.form.city)
    }
}
