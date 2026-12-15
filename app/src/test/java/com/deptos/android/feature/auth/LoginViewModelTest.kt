package com.deptos.android.feature.auth

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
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
class LoginViewModelTest {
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
    ) = LoginViewModel(gateway, handle)

    @Test
    fun `el estado inicial consulta si el alta esta abierta`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway(signupOpenResult = Result.success(true))
        val viewModel = viewModel(gateway)

        viewModel.uiState.test {
            assertEquals("", awaitItem().email)
            advanceUntilIdle()
            assertTrue(awaitItem().signupOpen)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `login exitoso limpia el error y la contrasena`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = viewModel(gateway)

        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.submit()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.submitting)
        assertNull(state.error)
        assertEquals("", state.password)
        assertEquals(TestData.email to TestData.password, gateway.lastLogin)
    }

    @Test
    fun `401 se traduce a credenciales invalidas`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway(loginResult = Result.failure(ApiFailure.InvalidCredentials()))
        val viewModel = viewModel(gateway)

        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password + "x")
        viewModel.submit()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.error is ApiFailure.InvalidCredentials)
        assertFalse(viewModel.uiState.value.submitting)
    }

    @Test
    fun `429 conserva los segundos de Retry-After`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway(loginResult = Result.failure(ApiFailure.LockedOut(120)))
        val viewModel = viewModel(gateway)

        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.submit()
        advanceUntilIdle()

        val error = viewModel.uiState.value.error
        assertTrue(error is ApiFailure.LockedOut)
        assertEquals(120, (error as ApiFailure.LockedOut).retryAfterSeconds)
    }

    @Test
    fun `campos vacios no llaman al backend`() = runTest(dispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = viewModel(gateway)

        viewModel.submit()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.missingFields)
        assertNull(gateway.lastLogin)
    }

    @Test
    fun `el email sobrevive a process death via SavedStateHandle`() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        viewModel(FakeAuthGateway(), handle).onEmailChange(TestData.email)

        val recreated = viewModel(FakeAuthGateway(), handle)

        assertEquals(TestData.email, recreated.uiState.value.email)
    }

    @Test
    fun `la contrasena nunca se persiste en SavedStateHandle`() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val viewModel = viewModel(handle = handle)

        viewModel.onPasswordChange(TestData.password)

        assertNull(handle.get<String>("password"))
        assertNull(handle.get<String>("contraseña"))
    }

    @Test
    fun `un fallo al consultar el alta permite reintentar sin habilitarla antes de confirmar`() = runTest(dispatcher) {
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
}
