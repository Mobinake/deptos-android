package com.deptos.android.feature.auth

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.TestData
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
class SignupViewModelTest {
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
        gateway: AuthGateway = FakeAuthGateway(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = SignupViewModel(gateway, handle)

    private fun fill(viewModel: SignupViewModel) {
        viewModel.onFirstnameChange("Dueño")
        viewModel.onLastnameChange("Org")
        viewModel.onRealmNameChange(TestData.realmName)
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
    }

    @Test
    fun `con el alta cerrada el formulario queda deshabilitado`() = runTest(dispatcher) {
        val viewModel = viewModel(FakeAuthGateway(signupOpenResult = Result.success(false)))

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.signupOpen)
    }

    @Test
    fun `campos vacios no llaman al gateway`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = viewModel(gateway)
        advanceUntilIdle()

        viewModel.submit()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.missingFields)
        assertNull(gateway.lastSignup)
    }

    @Test
    fun `el alta envia owner y organizacion y limpia la clave`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = viewModel(gateway)
        advanceUntilIdle()
        fill(viewModel)

        viewModel.submit()
        advanceUntilIdle()

        val request = gateway.lastSignup
        assertEquals(TestData.realmName, request?.realmName)
        assertEquals(TestData.email, request?.email)
        assertEquals("", viewModel.uiState.value.password)
        assertFalse(viewModel.uiState.value.submitting)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `un 403 del servidor cierra el alta`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway(
            signupResult = Result.failure(ApiFailure.Forbidden("El alta inicial ya está cerrada")),
        )
        val viewModel = viewModel(gateway)
        advanceUntilIdle()
        fill(viewModel)

        viewModel.submit()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.signupOpen)
        assertTrue(state.error is ApiFailure.Forbidden)
    }

    @Test
    fun `un fallo de la consulta del alta no se toma como cerrada y permite reintentar`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway(
            signupOpenResult = Result.failure(ApiFailure.Network(java.io.IOException("Sin red"))),
        )
        val viewModel = viewModel(gateway)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.signupOpen)
        assertTrue(viewModel.uiState.value.signupCheckFailed)

        gateway.signupOpenResult = Result.success(true)
        viewModel.retrySignupOpen()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.signupOpen)
        assertFalse(viewModel.uiState.value.signupCheckFailed)
    }

    @Test
    fun `antes de confirmar el alta no esta habilitada`() = runTest(dispatcher) {
        val viewModel = viewModel(FakeAuthGateway(signupOpenResult = Result.success(true)))

        assertFalse(viewModel.uiState.value.signupOpen)

        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.signupOpen)
    }

    @Test
    fun `los datos del formulario sobreviven a process death`() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val first = viewModel(handle = handle)
        advanceUntilIdle()
        fill(first)

        val recreated = viewModel(handle = handle)

        assertEquals(TestData.realmName, recreated.uiState.value.realmName)
        assertEquals(TestData.email, recreated.uiState.value.email)
        assertEquals("", recreated.uiState.value.password)
    }
}
