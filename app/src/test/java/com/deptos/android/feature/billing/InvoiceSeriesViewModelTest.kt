package com.deptos.android.feature.billing

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeReceiptSeriesRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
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
class InvoiceSeriesViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        repository: FakeReceiptSeriesRepository,
        state: SessionState = SessionState.LoggedIn(ownerUser()),
    ) = InvoiceSeriesViewModel(
        repository = repository,
        auth = FakeAuthGateway(initialState = state),
        savedStateHandle = SavedStateHandle(),
    )

    @Test
    fun `lista series de recibos y refresca al iniciar`() = runTest {
        val repository = FakeReceiptSeriesRepository(
            listOf(
                ReceiptSeries(
                    id = 3,
                    name = "Recibos 2026",
                    prefix = "R",
                    initialNumber = 100,
                    nextNumber = 105,
                    timbrado = "80012345",
                    active = true,
                ),
            ),
        )
        val vm = viewModel(repository)

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertTrue(state.canManage)
        assertEquals(1, state.series.size)
        assertEquals("R", state.series.single().prefix)
        assertEquals(105, state.series.single().nextNumber)
        assertEquals(1, repository.refreshCalls)
    }

    @Test
    fun `colaborador sin realm manage no abre formulario ni crea`() = runTest {
        val repository = FakeReceiptSeriesRepository()
        val vm = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))

        assertFalse(vm.uiState.value.canManage)
        vm.openForm()
        assertFalse(vm.uiState.value.formVisible)
        vm.onPrefixChange("R")
        vm.submit()
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `formulario valida prefijo numero inicial fechas y rango`() = runTest {
        val repository = FakeReceiptSeriesRepository()
        val vm = viewModel(repository)
        vm.openForm()
        assertTrue(vm.uiState.value.formVisible)

        vm.submit()
        assertTrue(vm.uiState.value.prefixError)
        assertTrue(repository.created.isEmpty())

        vm.onPrefixChange("R")
        vm.onInitialNumberChange("0")
        vm.submit()
        assertTrue(vm.uiState.value.initialNumberError)

        vm.onInitialNumberChange("10")
        vm.onValidFromChange("2026-13-01")
        vm.submit()
        assertTrue(vm.uiState.value.datesError)

        vm.onValidFromChange("2026-06-01")
        vm.onValidUntilChange("2026-01-01")
        vm.submit()
        assertTrue(vm.uiState.value.rangeError)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `crear serie valida envia borrador completo y limpia el formulario`() = runTest {
        val repository = FakeReceiptSeriesRepository()
        val vm = viewModel(repository)
        vm.openForm()
        vm.onNameChange(" Recibos 2026 ")
        vm.onPrefixChange(" R ")
        vm.onInitialNumberChange("100")
        vm.onTimbradoChange(" 80012345 ")
        vm.onValidFromChange("2026-01-01")
        vm.onValidUntilChange("2026-12-31")
        vm.onActiveChange(true)
        vm.submit()

        val draft = repository.created.single()
        assertEquals("Recibos 2026", draft.name)
        assertEquals("R", draft.prefix)
        assertEquals(100, draft.initialNumber)
        assertEquals("80012345", draft.timbrado)
        assertEquals("2026-01-01", draft.validFrom)
        assertEquals("2026-12-31", draft.validUntil)
        assertTrue(draft.active)
        val state = vm.uiState.value
        assertFalse(state.formVisible)
        assertEquals("", state.prefix)
        assertEquals("1", state.initialNumber)
        assertEquals(BillingMessage.CREATED, state.message)
        assertEquals(1, state.series.size)
    }

    @Test
    fun `activar y eliminar serie llaman al repositorio`() = runTest {
        val repository = FakeReceiptSeriesRepository(
            listOf(ReceiptSeries(id = 3, prefix = "R", initialNumber = 1, nextNumber = 1, active = true)),
        )
        val vm = viewModel(repository)

        vm.toggleActive(vm.uiState.value.series.single())
        assertEquals(listOf(3 to false), repository.activeChanges)
        assertFalse(vm.uiState.value.series.single().active)
        assertEquals(BillingMessage.UPDATED, vm.uiState.value.message)
        vm.consumeMessage()
        assertNull(vm.uiState.value.message)

        vm.delete(vm.uiState.value.series.single())
        assertEquals(listOf(3), repository.deleted)
        assertTrue(vm.uiState.value.series.isEmpty())
        assertEquals(BillingMessage.DELETED, vm.uiState.value.message)
    }

    @Test
    fun `crear serie inactiva la conserva tras refresh y permite activarla`() = runTest {
        val repository = FakeReceiptSeriesRepository()
        val vm = viewModel(repository)
        vm.openForm()
        vm.onPrefixChange("R")
        vm.onInitialNumberChange("100")
        vm.submit()

        val created = vm.uiState.value.series.single()
        assertFalse(created.active)

        vm.refresh()
        val afterRefresh = vm.uiState.value.series
        assertEquals(listOf(created.id), afterRefresh.map { it.id })
        assertFalse(afterRefresh.single().active)

        vm.toggleActive(afterRefresh.single())
        assertEquals(listOf(created.id to true), repository.activeChanges)
        assertTrue(vm.uiState.value.series.single().active)
    }
}
