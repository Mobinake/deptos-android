package com.deptos.android.feature.settings

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeDashboardRepository
import com.deptos.android.testing.FakeEmailRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.MemoryLanguageStorage
import com.deptos.android.testing.MemoryServerUrlStorage
import com.deptos.android.testing.TestData
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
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
class SettingsViewModelTest {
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
        auth: FakeAuthGateway = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser())),
        repository: FakeRealmRepository = FakeRealmRepository(),
        serverUrls: MemoryServerUrlStorage = MemoryServerUrlStorage(),
        handle: SavedStateHandle = SavedStateHandle(),
        dashboard: FakeDashboardRepository = FakeDashboardRepository(),
        languageStore: MemoryLanguageStorage = MemoryLanguageStorage(),
    ) = SettingsViewModel(auth, repository, FakeEmailRepository(), serverUrls, handle, dashboard, languageStore)

    @Test
    fun `muestra los datos de la organizacion cacheados`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(organization = sampleOrganization(name = "Org Demo"))
        val viewModel = viewModel(repository = repository)

        advanceUntilIdle()

        assertEquals("Org Demo", viewModel.uiState.value.organization?.name)
    }

    @Test
    fun `el owner puede editar la organizacion y el colaborador no`() = runTest(dispatcher) {
        val owner = viewModel()
        val collaborator = viewModel(
            auth = FakeAuthGateway(initialState = SessionState.LoggedIn(collaboratorUser())),
        )
        advanceUntilIdle()

        assertTrue(owner.uiState.value.canManageRealm)
        assertTrue(owner.uiState.value.canManageMembers)
        assertFalse(collaborator.uiState.value.canManageRealm)
        assertFalse(collaborator.uiState.value.canManageMembers)
    }

    @Test
    fun `contrasenas distintas no llaman al backend`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.onCurrentPasswordChange(TestData.password)
        viewModel.onNewPasswordChange(TestData.newPassword)
        viewModel.onRepeatPasswordChange(TestData.newPassword + "distinta")
        viewModel.changePassword()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.passwordMismatch)
        assertNull(auth.lastPasswordChange)
    }

    @Test
    fun `campos vacios de contrasena no llaman al backend`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.changePassword()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.passwordMissingFields)
        assertNull(auth.lastPasswordChange)
    }

    @Test
    fun `cambio de contrasena exitoso limpia los campos`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.onCurrentPasswordChange(TestData.password)
        viewModel.onNewPasswordChange(TestData.newPassword)
        viewModel.onRepeatPasswordChange(TestData.newPassword)
        viewModel.changePassword()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.passwordChanged)
        assertEquals("", viewModel.uiState.value.newPassword)
        assertEquals(TestData.password to TestData.newPassword, auth.lastPasswordChange)
    }

    @Test
    fun `un 401 al cambiar la clave queda como error`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(
            initialState = SessionState.LoggedIn(ownerUser()),
            changePasswordResult = Result.failure(ApiFailure.Unauthorized()),
        )
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.onCurrentPasswordChange(TestData.password)
        viewModel.onNewPasswordChange(TestData.newPassword)
        viewModel.onRepeatPasswordChange(TestData.newPassword)
        viewModel.changePassword()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.passwordError is ApiFailure.Unauthorized)
        assertFalse(viewModel.uiState.value.passwordChanged)
    }

    @Test
    fun `guardar la url la persiste en el gateway`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.onServerUrlChange("https://otro.example.test/")
        viewModel.saveServerUrl()
        advanceUntilIdle()

        assertEquals("https://otro.example.test/", auth.lastServerUrl)
        assertTrue(viewModel.uiState.value.serverUrlSaved)
        assertNull(viewModel.uiState.value.serverUrlError)
    }

    @Test
    fun `una url rechazada muestra el error`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()), overrideServerUrlResult = false)
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.onServerUrlChange("no-es-url")
        viewModel.saveServerUrl()
        advanceUntilIdle()

        assertEquals(SettingsViewModel.SERVER_URL_INVALID, viewModel.uiState.value.serverUrlError)
        assertFalse(viewModel.uiState.value.serverUrlSaved)
    }

    @Test
    fun `cerrar sesion delega en el gateway`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.logout()
        advanceUntilIdle()

        assertTrue(auth.state.value is SessionState.LoggedOut)
    }

    @Test
    fun `observa las operaciones pendientes de la cola offline`() = runTest(dispatcher) {
        val dashboard = FakeDashboardRepository(initialPendingOps = 3)
        val viewModel = viewModel(dashboard = dashboard)
        advanceUntilIdle()

        assertEquals(3, viewModel.uiState.value.pendingOps)

        dashboard.setPendingOps(1)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.pendingOps)
    }

    @Test
    fun `cerrar sesion pide confirmacion y no sale hasta confirmar`() = runTest(dispatcher) {
        val auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser()))
        val viewModel = viewModel(auth = auth)
        advanceUntilIdle()

        viewModel.requestLogout()

        assertTrue(viewModel.uiState.value.logoutConfirmVisible)
        assertTrue(auth.state.value is SessionState.LoggedIn)

        viewModel.cancelLogout()

        assertFalse(viewModel.uiState.value.logoutConfirmVisible)
        assertTrue(auth.state.value is SessionState.LoggedIn)

        viewModel.requestLogout()
        viewModel.confirmLogout()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.logoutConfirmVisible)
        assertTrue(auth.state.value is SessionState.LoggedOut)
    }

    @Test
    fun `muestra el idioma guardado al iniciar`() = runTest(dispatcher) {
        val viewModel = viewModel(languageStore = MemoryLanguageStorage(AppLanguage.PORTUGUESE))
        advanceUntilIdle()

        assertEquals(AppLanguage.PORTUGUESE, viewModel.uiState.value.language)
    }

    @Test
    fun `seleccionar idioma lo persiste en el store`() = runTest(dispatcher) {
        val store = MemoryLanguageStorage()
        val viewModel = viewModel(languageStore = store)
        advanceUntilIdle()

        assertEquals(AppLanguage.SPANISH, viewModel.uiState.value.language)

        viewModel.selectLanguage(AppLanguage.PORTUGUESE)
        advanceUntilIdle()

        assertEquals(AppLanguage.PORTUGUESE, viewModel.uiState.value.language)
        assertEquals(AppLanguage.PORTUGUESE, store.read())
    }
}
