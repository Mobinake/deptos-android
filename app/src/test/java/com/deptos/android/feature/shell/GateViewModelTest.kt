package com.deptos.android.feature.shell

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.MemoryOnboardingStorage
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.freshOrganization
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
import java.io.IOException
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

    private fun viewModel(
        auth: AuthGateway,
        storage: MemoryOnboardingStorage,
        repository: FakeRealmRepository = FakeRealmRepository(organization = freshOrganization()),
    ) = GateViewModel(
        auth = auth,
        onboardingStorage = storage,
        realmRepository = repository,
    )

    @Test
    fun `el owner sin onboarding completado y sin datos en el server entra al onboarding`() = runTest(dispatcher) {
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = null),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.loading)
        assertTrue(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el owner con onboarding completado va al shell`() = runTest(dispatcher) {
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = 10),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el completion de otra organizacion no saltea el onboarding si el server no tiene datos`() = runTest(dispatcher) {
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = 99),
        )

        advanceUntilIdle()

        assertTrue(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `si el server ya tiene la organizacion configurada no muestra onboarding en un dispositivo nuevo`() =
        runTest(dispatcher) {
            val storage = MemoryOnboardingStorage(initialRealm = null)
            val repository = FakeRealmRepository(
                organization = sampleOrganization(id = 10),
                refreshResult = Result.success(sampleOrganization(id = 10)),
            )
            val viewModel = viewModel(
                FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
                storage,
                repository,
            )

            advanceUntilIdle()

            assertFalse(viewModel.state.value.needsOnboarding)
            assertEquals(10, storage.completedRealmId.first())
        }

    @Test
    fun `si el refresh falla pero la cache local tiene datos configurados no muestra onboarding`() =
        runTest(dispatcher) {
            val storage = MemoryOnboardingStorage(initialRealm = null)
            val repository = FakeRealmRepository(
                organization = sampleOrganization(id = 10),
                refreshResult = Result.failure(ApiFailure.Network(IOException("offline"))),
            )
            val viewModel = viewModel(
                FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
                storage,
                repository,
            )

            advanceUntilIdle()

            assertFalse(viewModel.state.value.needsOnboarding)
            assertEquals(10, storage.completedRealmId.first())
        }

    @Test
    fun `si el refresh falla y no hay datos configurados mantiene el onboarding`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            organization = freshOrganization(id = 10),
            refreshResult = Result.failure(ApiFailure.Network(IOException("offline"))),
        )
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = null),
            repository,
        )

        advanceUntilIdle()

        assertTrue(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `el colaborador nunca ve el onboarding`() = runTest(dispatcher) {
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(collaboratorUser(realmId = 10))),
            MemoryOnboardingStorage(initialRealm = null),
        )

        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
    }

    @Test
    fun `completar el onboarding marca el realm actual`() = runTest(dispatcher) {
        val storage = MemoryOnboardingStorage(initialRealm = null)
        val viewModel = viewModel(
            FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser(realmId = 42))),
            storage,
            FakeRealmRepository(organization = freshOrganization(id = 42)),
        )
        advanceUntilIdle()

        viewModel.complete()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.needsOnboarding)
        assertEquals(42, storage.completedRealmId.first())
    }
}
