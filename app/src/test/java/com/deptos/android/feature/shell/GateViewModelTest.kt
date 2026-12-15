package com.deptos.android.feature.shell

import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.MemoryOnboardingStorage
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GateViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `el owner sin onboarding completado entra al onboarding`() = runTest(dispatcher) {
        val viewModel = GateViewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = null),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.loading)
        assertTrue(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el owner con onboarding completado va al shell`() = runTest(dispatcher) {
        val viewModel = GateViewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = 10),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el completion de otra organizacion no saltea el onboarding`() = runTest(dispatcher) {
        val viewModel = GateViewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = 99),
        )

        advanceUntilIdle()

        assertTrue(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el colaborador nunca ve el onboarding`() = runTest(dispatcher) {
        val viewModel = GateViewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(collaboratorUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = null),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `completar el onboarding marca el realm actual`() = runTest(dispatcher) {
        val storage = MemoryOnboardingStorage(initialRealm = null)
        val viewModel = GateViewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 42))),
            storage,
        )
        advanceUntilIdle()

        viewModel.complete()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
        assertEquals(42, storage.completedRealmId.first())
    }
}
