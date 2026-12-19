package com.deptos.android.feature.leases

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeLeaseRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.testJson
import java.io.IOException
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
class LeasesViewModelTest {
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
        repository: FakeLeaseRepository = FakeLeaseRepository(),
        state: SessionState = SessionState.LoggedIn(ownerUser()),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = LeasesViewModel(repository, FakeAuthGateway(initialState = state), handle, testJson)

    @Test
    fun `lista plantillas y filtra solo activas con Turbine`() = runTest {
        val repository = FakeLeaseRepository(
            listOf(
                sampleLease(localId = "l1", name = "Mensual", active = true),
                sampleLease(localId = "l2", name = "Anual", active = false),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.uiState.test {
            val state = awaitItem()
            assertFalse(state.loading)
            assertEquals(2, state.leases.size)
            assertFalse(state.activeOnly)
        }

        viewModel.onActiveOnlyChange(true)
        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state.activeOnly)
            assertEquals(listOf("l1"), state.leases.map { it.localId })
        }
    }

    @Test
    fun `filtra por estado ordena y distingue lista vacia de filtros`() = runTest {
        val repository = FakeLeaseRepository(
            listOf(
                sampleLease(localId = "l1", name = "Anual", active = false, numberOfTerms = 1),
                sampleLease(localId = "l2", name = "Mensual", active = true, numberOfTerms = 4),
                sampleLease(localId = "l3", name = "Semanal", active = true, numberOfTerms = 12),
            ),
        )
        val viewModel = viewModel(repository)

        assertTrue(viewModel.uiState.value.hasAnyData)
        assertEquals(listOf("l1", "l2", "l3"), viewModel.uiState.value.leases.map { it.localId })

        viewModel.onActiveFilterChange(LeaseStatusFilter.ACTIVE)
        assertEquals(listOf("l2", "l3"), viewModel.uiState.value.leases.map { it.localId })

        viewModel.onSortOrderChange(LeaseSortOrder.TERMS_DESC)
        assertEquals(listOf("l3", "l2"), viewModel.uiState.value.leases.map { it.localId })

        viewModel.onActiveFilterChange(LeaseStatusFilter.INACTIVE)
        assertEquals(listOf("l1"), viewModel.uiState.value.leases.map { it.localId })

        viewModel.onActiveOnlyChange(false)
        assertFalse(viewModel.uiState.value.activeOnly)
        assertEquals(3, viewModel.uiState.value.leases.size)

        viewModel.onActiveFilterChange(LeaseStatusFilter.INACTIVE)
        viewModel.onSortOrderChange(LeaseSortOrder.NAME_DESC)
        viewModel.onActiveFilterChange(LeaseStatusFilter.ACTIVE)
        viewModel.clearFilters()
        assertFalse(viewModel.uiState.value.hasActiveFilters)
        assertEquals(3, viewModel.uiState.value.leases.size)
    }

    @Test
    fun `sin datos hasAnyData es falso`() = runTest {
        val viewModel = viewModel(FakeLeaseRepository())

        assertFalse(viewModel.uiState.value.hasAnyData)
        assertTrue(viewModel.uiState.value.leases.isEmpty())
    }

    @Test
    fun `validar nombre y cantidad de periodos y crear plantilla`() = runTest {
        val repository = FakeLeaseRepository()
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(LeaseForm(name = "", numberOfTerms = "0"))
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        assertTrue(viewModel.uiState.value.nameError)
        assertTrue(viewModel.uiState.value.termsError)

        viewModel.onFormChange(
            LeaseForm(
                name = "Mensual 12",
                description = "Contrato estándar",
                numberOfTerms = "12",
                timeRange = LeaseTimeRange.MONTHS.wire,
                active = true,
                autoRenew = true,
            ),
        )
        viewModel.submit()

        val draft = repository.created.single()
        assertEquals("Mensual 12", draft.name)
        assertEquals(12, draft.numberOfTerms)
        assertEquals(LeaseTimeRange.MONTHS, draft.timeRange)
        assertTrue(draft.autoRenew)
        assertFalse(viewModel.uiState.value.formVisible)
    }

    @Test
    fun `el formulario sobrevive a process death`() = runTest {
        val repository = FakeLeaseRepository()
        val handle = SavedStateHandle()
        val first = viewModel(repository, handle = handle)
        first.openCreateForm()
        first.onFormChange(LeaseForm(name = "Borrador", numberOfTerms = "6", timeRange = LeaseTimeRange.WEEKS.wire))

        val recreated = viewModel(repository, handle = handle)

        assertTrue(recreated.uiState.value.formVisible)
        assertEquals("Borrador", recreated.uiState.value.form.name)
        assertEquals("6", recreated.uiState.value.form.numberOfTerms)
        assertEquals(LeaseTimeRange.WEEKS.wire, recreated.uiState.value.form.timeRange)
    }

    @Test
    fun `el colaborador abre detalle read-only en lugar del formulario`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual", numberOfTerms = 6)
        val repository = FakeLeaseRepository(listOf(lease))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.openLease(lease)

        val state = viewModel.uiState.value
        assertFalse(state.canWrite)
        assertTrue(state.detailVisible)
        assertFalse(state.formVisible)
        assertEquals("l1", state.detailLease?.localId)
        assertNull(state.editingLocalId)

        viewModel.closeDetail()

        assertFalse(viewModel.uiState.value.detailVisible)
        assertNull(viewModel.uiState.value.detailLease)
    }

    @Test
    fun `la ruta abierta para colaborador muestra el detalle read-only`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual")
        val repository = FakeLeaseRepository(listOf(lease))
        val handle = SavedStateHandle(mapOf("openLocalId" to "l1"))

        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()), handle = handle)

        assertTrue(viewModel.uiState.value.detailVisible)
        assertFalse(viewModel.uiState.value.formVisible)
        assertEquals("l1", viewModel.uiState.value.detailLease?.localId)
        assertNull(handle.get<String>("openLocalId"))
    }

    @Test
    fun `el owner con lease_write abre el formulario al tocar una plantilla`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual")
        val repository = FakeLeaseRepository(listOf(lease))
        val viewModel = viewModel(repository)

        viewModel.openLease(lease)

        val state = viewModel.uiState.value
        assertTrue(state.formVisible)
        assertFalse(state.detailVisible)
        assertEquals("l1", state.editingLocalId)
        assertEquals("Mensual", state.form.name)
    }

    @Test
    fun `el detalle read-only sobrevive a process death`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Anual")
        val repository = FakeLeaseRepository(listOf(lease))
        val handle = SavedStateHandle()
        val first = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()), handle = handle)

        first.openLease(lease)

        val recreated = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()), handle = handle)

        assertTrue(recreated.uiState.value.detailVisible)
        assertEquals("l1", recreated.uiState.value.detailLease?.localId)
        assertFalse(recreated.uiState.value.formVisible)
    }

    @Test
    fun `el colaborador sin lease_write no puede crear ni eliminar`() = runTest {
        val lease = sampleLease(localId = "l1", name = "Mensual", serverId = 3)
        val repository = FakeLeaseRepository(listOf(lease))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.openCreateForm()
        viewModel.onFormChange(LeaseForm(name = "No permitida"))
        viewModel.submit()
        viewModel.deleteLease("l1")

        assertFalse(viewModel.uiState.value.canWrite)
        assertTrue(repository.created.isEmpty())
        assertTrue(repository.deleted.isEmpty())
    }

    @Test
    fun `editar y eliminar plantilla existente`() = runTest {
        val lease = sampleLease(
            localId = "l1",
            serverId = 3,
            name = "Mensual",
            numberOfTerms = 12,
            syncStatus = SyncStatus.SYNCED,
        )
        val repository = FakeLeaseRepository(listOf(lease))
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        assertEquals("l1", viewModel.uiState.value.editingLocalId)
        viewModel.onFormChange(
            viewModel.uiState.value.form.copy(name = "Anual", numberOfTerms = "1", timeRange = LeaseTimeRange.YEARS.wire),
        )
        viewModel.submit()

        assertEquals("l1", repository.updated.single().first)
        assertEquals(1, repository.updated.single().second.numberOfTerms)
        assertEquals(LeaseTimeRange.YEARS, repository.updated.single().second.timeRange)

        viewModel.openEditForm(lease)
        viewModel.deleteLease("l1")
        assertEquals(listOf("l1"), repository.deleted)
        assertFalse(viewModel.uiState.value.formVisible)
    }

    @Test
    fun `conflicto de plantilla se reintenta desde la UI`() = runTest {
        val lease = sampleLease(localId = "l1", syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakeLeaseRepository(listOf(lease))
        val viewModel = viewModel(repository)

        viewModel.retryConflict("l1")

        assertEquals(listOf("l1"), repository.retried)
        viewModel.uiState.test {
            assertEquals(SyncStatus.PENDING_CREATE, awaitItem().leases.single().syncStatus)
        }
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `abre la plantilla cuando la ruta trae openLocalId`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual")
        val repository = FakeLeaseRepository(listOf(lease))
        val handle = SavedStateHandle(mapOf("openLocalId" to "l1"))

        val viewModel = viewModel(repository, handle = handle)

        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals("l1", viewModel.uiState.value.editingLocalId)
        assertEquals("Mensual", viewModel.uiState.value.form.name)
        assertNull(handle.get<String>("openLocalId"))
    }

    @Test
    fun `resuelve openServerId contra el cache local para abrir la plantilla`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Anual")
        val repository = FakeLeaseRepository(listOf(lease))
        val handle = SavedStateHandle(mapOf("openLocalId" to "remote-3", "openServerId" to 3))

        val viewModel = viewModel(repository, handle = handle)

        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals("l1", viewModel.uiState.value.editingLocalId)
        assertEquals("Anual", viewModel.uiState.value.form.name)
        assertNull(handle.get<Int>("openServerId"))
    }

    @Test
    fun `un guardado en curso bloquea cerrar o abrir otra plantilla y bloquea borrar`() = runTest {
        val repository = FakeLeaseRepository()
        val gate = CompletableDeferred<Unit>()
        repository.createGate = gate
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(LeaseForm(name = "Original", numberOfTerms = "12"))
        viewModel.submit()
        assertTrue(viewModel.uiState.value.saving)

        viewModel.closeForm()
        viewModel.openCreateForm()
        viewModel.deleteLease("l1")

        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals("Original", viewModel.uiState.value.form.name)
        assertTrue(repository.deleted.isEmpty())

        gate.complete(Unit)

        assertFalse(viewModel.uiState.value.formVisible)
        assertFalse(viewModel.uiState.value.saving)
        assertEquals(1, repository.created.size)
    }

    @Test
    fun `un borrado en curso bloquea cerrar o abrir otra plantilla y bloquea guardar`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual")
        val other = sampleLease(localId = "l2", serverId = 4, name = "Anual")
        val repository = FakeLeaseRepository(listOf(lease, other))
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        viewModel.deleteLease("l1")
        assertTrue(viewModel.uiState.value.deleting)

        viewModel.closeForm()
        viewModel.openEditForm(other)
        viewModel.submit()

        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals("l1", viewModel.uiState.value.editingLocalId)
        assertTrue(repository.updated.isEmpty())

        gate.complete(Unit)

        assertFalse(viewModel.uiState.value.formVisible)
        assertFalse(viewModel.uiState.value.deleting)
        assertNull(viewModel.uiState.value.editingLocalId)
    }

    @Test
    fun `delete-check bloqueado muestra dependencias e impide confirmar`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 7)
        val repository = FakeLeaseRepository(listOf(lease))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "lease",
                id = 7,
                name = lease.name,
                blocked = true,
                reason = "La plantilla de contrato está asignada a un inquilino.",
                counts = mapOf("tenants_total" to 2, "active_tenants" to 1, "terminated_tenants" to 1),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        viewModel.requestDelete("l1")

        val state = viewModel.uiState.value
        assertEquals(listOf(7), repository.deleteCheckCalls)
        assertTrue(state.deleteCheckVisible)
        assertFalse(state.deleteCheckLoading)
        assertTrue(state.deleteCheck?.blocked == true)
        assertEquals(2, state.deleteCheck?.counts?.get("tenants_total"))

        viewModel.confirmDelete()

        assertTrue(repository.deleted.isEmpty())
        assertTrue(viewModel.uiState.value.deleteCheckVisible)
    }

    @Test
    fun `delete-check permitido confirma y elimina la plantilla`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 7)
        val repository = FakeLeaseRepository(listOf(lease))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "lease",
                id = 7,
                name = lease.name,
                blocked = false,
                counts = mapOf("tenants_total" to 0, "active_tenants" to 0, "terminated_tenants" to 0),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        viewModel.requestDelete("l1")
        viewModel.confirmDelete()

        assertEquals(listOf("l1"), repository.deleted)
        assertFalse(viewModel.uiState.value.deleteCheckVisible)
        assertTrue(viewModel.uiState.value.deleted)
    }

    @Test
    fun `delete-check offline informa el error y no bloquea la eliminacion local`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 7)
        val repository = FakeLeaseRepository(listOf(lease))
        repository.deleteCheckResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        viewModel.requestDelete("l1")

        val state = viewModel.uiState.value
        assertTrue(state.deleteCheckVisible)
        assertNull(state.deleteCheck)
        assertTrue(state.deleteCheckError is ApiFailure.Network)

        viewModel.confirmDelete()

        assertEquals(listOf("l1"), repository.deleted)
    }

    @Test
    fun `aviso de duplicado en alta pide confirmacion y luego guarda`() = runTest {
        val repository = FakeLeaseRepository()
        repository.duplicateWarningResult = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 3, name = "Mensual 12")),
            message = "Ya existe un plan de contrato con el mismo nombre: Mensual 12.",
        )
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(LeaseForm(name = "Mensual 12", numberOfTerms = "12"))
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        assertFalse(viewModel.uiState.value.saving)
        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals(
            repository.duplicateWarningResult,
            viewModel.uiState.value.duplicateWarning,
        )

        viewModel.submit()

        assertEquals(1, repository.created.size)
        assertNull(viewModel.uiState.value.duplicateWarning)
        assertFalse(viewModel.uiState.value.formVisible)
        assertTrue(viewModel.uiState.value.saved)
    }

    @Test
    fun `editar plan con nombre cambiado limpia el aviso de duplicado`() = runTest {
        val lease = sampleLease(localId = "l1", serverId = 5, name = "Mensual 12")
        val repository = FakeLeaseRepository(listOf(lease))
        repository.duplicateWarningResult = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 3, name = "Mensual 12")),
            message = "Ya existe un plan de contrato con el mismo nombre: Mensual 12.",
        )
        val viewModel = viewModel(repository)

        viewModel.openEditForm(lease)
        viewModel.submit()
        assertEquals(
            repository.duplicateWarningResult,
            viewModel.uiState.value.duplicateWarning,
        )
        assertTrue(repository.updated.isEmpty())

        viewModel.onFormChange(LeaseForm(name = "Mensual 24", numberOfTerms = "24"))
        assertNull(viewModel.uiState.value.duplicateWarning)
        repository.duplicateWarningResult = null

        viewModel.submit()
        assertEquals(1, repository.updated.size)
    }
}
