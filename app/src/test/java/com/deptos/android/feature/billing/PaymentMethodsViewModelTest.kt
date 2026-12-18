package com.deptos.android.feature.billing

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakePaymentMethodRepository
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
class PaymentMethodsViewModelTest {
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
        repository: FakePaymentMethodRepository,
        state: SessionState = SessionState.LoggedIn(ownerUser()),
    ) = PaymentMethodsViewModel(
        repository = repository,
        auth = FakeAuthGateway(initialState = state),
        savedStateHandle = SavedStateHandle(),
    )

    @Test
    fun `lista metodos activos e inactivos y pide catalogo completo`() = runTest {
        val repository = FakePaymentMethodRepository(
            listOf(
                PaymentMethod(id = 1, code = "transfer", name = "Transferencia", isStandard = true, active = true),
                PaymentMethod(id = 7, code = "alias_sipap", name = "Alias SIPAP", active = false),
            ),
        )
        val vm = viewModel(repository)

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertTrue(state.canManage)
        assertEquals(listOf("transfer", "alias_sipap"), state.methods.map { it.code })
        assertEquals(listOf(true), repository.refreshCalls)
    }

    @Test
    fun `colaborador sin realm manage no crea ni modifica metodos`() = runTest {
        val repository = FakePaymentMethodRepository()
        val vm = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))

        assertFalse(vm.uiState.value.canManage)
        vm.onNameChange("Efectivo")
        vm.create()
        vm.toggleActive(PaymentMethod(id = 1, code = "cash", name = "Efectivo", active = true))
        vm.delete(PaymentMethod(id = 1, code = "cash", name = "Efectivo"))

        assertTrue(repository.created.isEmpty())
        assertTrue(repository.updates.isEmpty())
        assertTrue(repository.deleted.isEmpty())
    }

    @Test
    fun `alta valida nombre y envia nombre y codigo`() = runTest {
        val repository = FakePaymentMethodRepository()
        val vm = viewModel(repository)

        vm.create()
        assertTrue(vm.uiState.value.nameError)
        assertTrue(repository.created.isEmpty())

        vm.onNameChange("Alias SIPAP")
        vm.onCodeChange("ALIAS_SIPAP")
        vm.create()

        assertEquals(listOf("Alias SIPAP" to "alias_sipap"), repository.created)
        val state = vm.uiState.value
        assertFalse(state.nameError)
        assertEquals("", state.name)
        assertEquals("", state.code)
        assertEquals(BillingMessage.CREATED, state.message)
    }

    @Test
    fun `activar desactivar y eliminar llaman al repositorio y avisan`() = runTest {
        val repository = FakePaymentMethodRepository(
            listOf(PaymentMethod(id = 7, code = "alias_sipap", name = "Alias SIPAP", active = true)),
        )
        val vm = viewModel(repository)

        vm.toggleActive(vm.uiState.value.methods.single())
        assertEquals(listOf(Triple(7, null, false)), repository.updates)
        assertEquals(BillingMessage.UPDATED, vm.uiState.value.message)
        assertFalse(vm.uiState.value.methods.single().active)
        vm.consumeMessage()
        assertNull(vm.uiState.value.message)

        vm.delete(vm.uiState.value.methods.single())
        assertEquals(listOf(7), repository.deleted)
        assertTrue(vm.uiState.value.methods.isEmpty())
        assertEquals(BillingMessage.DELETED, vm.uiState.value.message)
    }
}
