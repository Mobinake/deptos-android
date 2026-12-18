package com.deptos.android.feature.access

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.TestData
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import java.util.UUID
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
class AccessViewModelTest {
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
    ) = AccessViewModel(repository, FakeAuthGateway(initialState = role), handle)

    private fun collaboratorMember(id: Int = 5) = OrganizationMember(
        id = id,
        email = "collab-" + UUID.randomUUID().toString().take(8) + "@deptos.test",
        firstname = "Colaborador",
        lastname = "Org",
        role = RealmRole.COLLABORATOR,
    )

    private fun inactiveMember(id: Int = 6) = OrganizationMember(
        id = id,
        email = "inactivo-" + UUID.randomUUID().toString().take(8) + "@deptos.test",
        firstname = "Luis",
        lastname = "Gómez",
        role = RealmRole.COLLABORATOR,
        isActive = false,
    )

    @Test
    fun `el owner carga los miembros de la organizacion`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.success(
                listOf(
                    OrganizationMember(id = 1, email = TestData.email, role = RealmRole.OWNER),
                    collaboratorMember(),
                ),
            ),
        )
        val viewModel = viewModel(repository)

        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.members.size)
        assertTrue(viewModel.uiState.value.canManage)
    }

    @Test
    fun `agregar colaborador envia los datos y limpia el formulario`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.onFirstnameChange("Ana")
        viewModel.onLastnameChange("Pérez")
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.addMember()
        advanceUntilIdle()

        val member = repository.addedMembers.single()
        assertEquals("Ana", member.firstname)
        assertEquals(TestData.email, member.email)
        assertEquals("", viewModel.uiState.value.email)
        assertEquals("", viewModel.uiState.value.password)
        assertTrue(viewModel.uiState.value.added)
        viewModel.consumeAdded()
        assertFalse(viewModel.uiState.value.added)
    }

    @Test
    fun `agregar con campos vacios no llama al repositorio`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.addMember()
        advanceUntilIdle()

        assertTrue(repository.addedMembers.isEmpty())
        assertTrue(viewModel.uiState.value.addMissingFields)
    }

    @Test
    fun `el colaborador no puede gestionar el acceso`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))
        advanceUntilIdle()

        viewModel.onFirstnameChange("Ana")
        viewModel.onLastnameChange("Pérez")
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.addMember()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.canManage)
        assertTrue(repository.addedMembers.isEmpty())
    }

    @Test
    fun `revocar acceso elimina al colaborador`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.removeMember(7)
        advanceUntilIdle()

        assertEquals(listOf(7), repository.removedIds)
        assertTrue(viewModel.uiState.value.removed)
        viewModel.consumeRemoved()
        assertFalse(viewModel.uiState.value.removed)
    }

    @Test
    fun `revocar acceso pide confirmacion antes de llamar al repositorio`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.requestRemoveMember(7)
        advanceUntilIdle()

        assertEquals(7, viewModel.uiState.value.pendingRemoveId)
        assertTrue(repository.removedIds.isEmpty())
        assertFalse(viewModel.uiState.value.removed)

        viewModel.cancelRemoveMember()

        assertNull(viewModel.uiState.value.pendingRemoveId)
        assertTrue(repository.removedIds.isEmpty())
    }

    @Test
    fun `confirmar revocacion elimina al colaborador`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.requestRemoveMember(7)
        viewModel.confirmRemoveMember()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingRemoveId)
        assertEquals(listOf(7), repository.removedIds)
        assertTrue(viewModel.uiState.value.removed)
    }

    @Test
    fun `el colaborador no puede pedir revocaciones`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))
        advanceUntilIdle()

        viewModel.requestRemoveMember(7)

        assertNull(viewModel.uiState.value.pendingRemoveId)
    }

    @Test
    fun `editar el formulario limpia la confirmacion de colaborador agregado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.onFirstnameChange("Ana")
        viewModel.onLastnameChange("Pérez")
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.addMember()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.added)

        viewModel.onFirstnameChange("Otra")

        assertFalse(viewModel.uiState.value.added)
    }

    @Test
    fun `un 409 al agregar queda en el estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            addMemberResult = Result.failure(ApiFailure.Conflict("Ya existe un colaborador", "MEMBER_LIMIT")),
        )
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.onFirstnameChange("Ana")
        viewModel.onLastnameChange("Pérez")
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)
        viewModel.addMember()
        advanceUntilIdle()

        val error = viewModel.uiState.value.addError
        assertTrue(error is ApiFailure.Conflict)
        assertFalse(viewModel.uiState.value.added)
    }

    @Test
    fun `el email del colaborador sobrevive a process death`() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val first = viewModel(handle = handle)
        advanceUntilIdle()
        first.onEmailChange(TestData.email)

        val recreated = viewModel(handle = handle)

        assertEquals(TestData.email, recreated.uiState.value.email)
        assertNull(recreated.uiState.value.addError)
    }

    @Test
    fun `reintentar carga los miembros tras un error`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.failure(ApiFailure.Server(503, "Servicio no disponible")),
        )
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.error is ApiFailure.Server)

        repository.membersResult = Result.success(listOf(collaboratorMember()))
        viewModel.load()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.loading)
        assertEquals(1, viewModel.uiState.value.members.size)
    }

    @Test
    fun `mientras agrega ignora cambios del formulario y luego limpia lo enviado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository()
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.onFirstnameChange("Ana")
        viewModel.onLastnameChange("Pérez")
        viewModel.onEmailChange(TestData.email)
        viewModel.onPasswordChange(TestData.password)

        viewModel.addMember()
        assertTrue(viewModel.uiState.value.adding)
        viewModel.onEmailChange("otro-" + TestData.email)

        assertEquals(TestData.email, viewModel.uiState.value.email)

        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.adding)
        assertTrue(viewModel.uiState.value.added)
        assertEquals("", viewModel.uiState.value.email)
        assertEquals(TestData.email, repository.addedMembers.single().email)
    }

    @Test
    fun `editar colaborador precarga los datos y envia los cambios`() = runTest(dispatcher) {
        val member = collaboratorMember(id = 5)
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(member)))
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.requestEditMember(5)

        assertEquals(5, viewModel.uiState.value.editingId)
        assertEquals(member.firstname, viewModel.uiState.value.editFirstname)
        assertEquals(member.email, viewModel.uiState.value.editEmail)

        viewModel.onEditFirstnameChange(" Ana María ")
        viewModel.onEditLastnameChange(" Pérez ")
        viewModel.onEditEmailChange(" ana@deptos.test ")
        viewModel.confirmEditMember()
        advanceUntilIdle()

        val (userId, update) = repository.updatedMembers.single()
        assertEquals(5, userId)
        assertEquals("Ana María", update.firstname)
        assertEquals("Pérez", update.lastname)
        assertEquals("ana@deptos.test", update.email)
        assertNull(viewModel.uiState.value.editingId)
        assertTrue(viewModel.uiState.value.updated)
        viewModel.consumeUpdated()
        assertFalse(viewModel.uiState.value.updated)
    }

    @Test
    fun `editar con campos vacios o email invalido no llama al repositorio`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(collaboratorMember(id = 5))))
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.requestEditMember(5)

        viewModel.onEditEmailChange("sin-arroba")
        viewModel.confirmEditMember()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.editEmailInvalid)
        assertTrue(repository.updatedMembers.isEmpty())

        viewModel.onEditEmailChange("ok@deptos.test")
        viewModel.onEditFirstnameChange("")
        viewModel.confirmEditMember()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.editMissingFields)
        assertTrue(repository.updatedMembers.isEmpty())
    }

    @Test
    fun `un 403 al editar queda en el estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.success(listOf(collaboratorMember(id = 5))),
        )
        repository.updateMemberResult = Result.failure(ApiFailure.Forbidden("Sin permiso", "FORBIDDEN"))
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.requestEditMember(5)

        viewModel.confirmEditMember()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.editError is ApiFailure.Forbidden)
        assertFalse(viewModel.uiState.value.updated)
        assertEquals(5, viewModel.uiState.value.editingId)
    }

    @Test
    fun `restablecer clave exige minimo 8 y confirmacion`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(collaboratorMember(id = 5))))
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.requestResetMemberPassword(5)
        val newPass = UUID.randomUUID().toString().take(8) + "-fin"
        val shortPass = newPass.take(7)
        val otherPass = UUID.randomUUID().toString()

        viewModel.onResetPassChange(shortPass)
        viewModel.onResetConfirmChange(shortPass)
        viewModel.confirmResetMemberPassword()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.resetTooShort)
        assertTrue(repository.resetPassCalls.isEmpty())

        viewModel.onResetPassChange(newPass)
        viewModel.onResetConfirmChange(otherPass)
        viewModel.confirmResetMemberPassword()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.resetMismatch)
        assertTrue(repository.resetPassCalls.isEmpty())

        viewModel.onResetConfirmChange(newPass)
        viewModel.confirmResetMemberPassword()
        advanceUntilIdle()

        assertEquals(5 to newPass, repository.resetPassCalls.single())
        assertNull(viewModel.uiState.value.resetId)
        assertEquals("", viewModel.uiState.value.resetPass)
        assertEquals("", viewModel.uiState.value.resetConfirm)
        assertTrue(viewModel.uiState.value.resetDone)
        viewModel.consumeResetDone()
        assertFalse(viewModel.uiState.value.resetDone)
    }

    @Test
    fun `restablecer clave con error 403 queda en el estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.success(listOf(collaboratorMember(id = 5))),
        )
        repository.resetMemberPassResult = Result.failure(ApiFailure.Forbidden("Sin permiso", "FORBIDDEN"))
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.requestResetMemberPassword(5)
        val newPass = UUID.randomUUID().toString()
        viewModel.onResetPassChange(newPass)
        viewModel.onResetConfirmChange(newPass)

        viewModel.confirmResetMemberPassword()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.resetError is ApiFailure.Forbidden)
        assertFalse(viewModel.uiState.value.resetDone)
        assertEquals(5, viewModel.uiState.value.resetId)
    }

    @Test
    fun `desactivar pide confirmacion y desactiva al colaborador activo`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(collaboratorMember(id = 5))))
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.requestToggleMember(5)
        assertEquals(5, viewModel.uiState.value.pendingToggleId)
        assertTrue(repository.deactivatedIds.isEmpty())

        viewModel.cancelToggleMember()
        assertNull(viewModel.uiState.value.pendingToggleId)
        assertTrue(repository.deactivatedIds.isEmpty())

        viewModel.requestToggleMember(5)
        viewModel.confirmToggleMember()
        advanceUntilIdle()

        assertEquals(listOf(5), repository.deactivatedIds)
        assertTrue(repository.activatedIds.isEmpty())
        assertNull(viewModel.uiState.value.pendingToggleId)
        assertTrue(viewModel.uiState.value.deactivated)
        assertFalse(viewModel.uiState.value.activated)
        viewModel.consumeDeactivated()
        assertFalse(viewModel.uiState.value.deactivated)
    }

    @Test
    fun `reactivar colaborador inactivo llama a activate y recarga`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(inactiveMember(id = 6))))
        val viewModel = viewModel(repository)
        advanceUntilIdle()
        viewModel.onShowInactiveChange(true)
        advanceUntilIdle()

        viewModel.requestToggleMember(6)
        viewModel.confirmToggleMember()
        advanceUntilIdle()

        assertEquals(listOf(6), repository.activatedIds)
        assertTrue(repository.deactivatedIds.isEmpty())
        assertTrue(viewModel.uiState.value.activated)
        assertFalse(viewModel.uiState.value.deactivated)
        viewModel.consumeActivated()
        assertFalse(viewModel.uiState.value.activated)
    }

    @Test
    fun `mostrar inactivos recarga los miembros con include_inactive`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.success(listOf(collaboratorMember(id = 5), inactiveMember(id = 6))),
        )
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        assertEquals(listOf(false), repository.membersIncludeInactiveCalls)
        assertEquals(1, viewModel.uiState.value.members.size)

        viewModel.onShowInactiveChange(true)
        advanceUntilIdle()

        assertEquals(listOf(false, true), repository.membersIncludeInactiveCalls)
        assertEquals(2, viewModel.uiState.value.members.size)
        assertTrue(viewModel.uiState.value.showInactive)
        assertFalse(viewModel.uiState.value.members.first { it.id == 6 }.isActive)

        viewModel.onShowInactiveChange(false)
        advanceUntilIdle()

        assertEquals(listOf(false, true, false), repository.membersIncludeInactiveCalls)
        assertEquals(1, viewModel.uiState.value.members.size)
    }

    @Test
    fun `un 403 al desactivar queda en el estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(
            membersResult = Result.success(listOf(collaboratorMember(id = 5))),
        )
        repository.deactivateMemberResult = Result.failure(ApiFailure.Forbidden("Sin permiso", "FORBIDDEN"))
        val viewModel = viewModel(repository)
        advanceUntilIdle()

        viewModel.requestToggleMember(5)
        viewModel.confirmToggleMember()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.error is ApiFailure.Forbidden)
        assertFalse(viewModel.uiState.value.deactivated)
        assertNull(viewModel.uiState.value.togglingId)
    }

    @Test
    fun `el colaborador no puede editar restablecer ni cambiar estado`() = runTest(dispatcher) {
        val repository = FakeRealmRepository(membersResult = Result.success(listOf(collaboratorMember(id = 5))))
        val viewModel = viewModel(repository, SessionState.LoggedIn(collaboratorUser()))
        advanceUntilIdle()

        viewModel.requestEditMember(5)
        viewModel.requestResetMemberPassword(5)
        viewModel.requestToggleMember(5)

        assertFalse(viewModel.uiState.value.canManage)
        assertNull(viewModel.uiState.value.editingId)
        assertNull(viewModel.uiState.value.resetId)
        assertNull(viewModel.uiState.value.pendingToggleId)
        assertTrue(repository.updatedMembers.isEmpty())
        assertTrue(repository.resetPassCalls.isEmpty())
        assertTrue(repository.deactivatedIds.isEmpty())
    }
}
