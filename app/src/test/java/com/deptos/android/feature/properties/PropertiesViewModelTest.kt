package com.deptos.android.feature.properties

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.sampleProperty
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
class PropertiesViewModelTest {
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
        repository: FakePropertyRepository = FakePropertyRepository(),
        state: SessionState = SessionState.LoggedIn(ownerUser()),
        handle: SavedStateHandle = SavedStateHandle(),
        realmRepository: FakeRealmRepository = FakeRealmRepository(),
    ) = PropertiesViewModel(
        repository,
        realmRepository,
        FakeAuthGateway(initialState = state),
        handle,
        testJson,
    )

    @Test
    fun `observa propiedades y filtra por busqueda y tipo con Turbine`() = runTest {
        val repository = FakePropertyRepository(
            listOf(
                sampleProperty(localId = "p1", name = "Depto Centro", type = PropertyKind.APARTMENT),
                sampleProperty(localId = "p2", name = "Oficina Norte", type = PropertyKind.OFFICE),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.uiState.test {
            val state = awaitItem()
            assertFalse(state.loading)
            assertEquals(2, state.properties.size)
            assertTrue(state.canWrite)
        }

        viewModel.onQueryChange("oficina")
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("oficina", state.query)
            assertEquals(listOf("p2"), state.properties.map { it.localId })
        }

        viewModel.onQueryChange("")
        viewModel.onKindFilterChange(PropertyKind.APARTMENT)
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals(PropertyKind.APARTMENT, state.kindFilter)
            assertEquals(listOf("p1"), state.properties.map { it.localId })
        }
    }

    @Test
    fun `filtra por estado ordena y distingue lista vacia de filtros`() = runTest {
        val repository = FakePropertyRepository(
            listOf(
                sampleProperty(
                    localId = "p1",
                    name = "Zeta",
                    price = "2000.00",
                    status = Property.STATUS_OCCUPIED,
                ),
                sampleProperty(
                    localId = "p2",
                    name = "Alfa",
                    price = "1000.00",
                    status = Property.STATUS_VACANT,
                ),
                sampleProperty(
                    localId = "p3",
                    name = "Beta",
                    price = "3000.00",
                    status = Property.STATUS_VACANT,
                ),
            ),
        )
        val viewModel = viewModel(repository)

        assertTrue(viewModel.uiState.value.hasAnyData)
        assertEquals(listOf("p2", "p3", "p1"), viewModel.uiState.value.properties.map { it.localId })

        viewModel.onStatusFilterChange(PropertyStatusFilter.VACANT)
        assertEquals(listOf("p2", "p3"), viewModel.uiState.value.properties.map { it.localId })

        viewModel.onSortOrderChange(PropertySortOrder.PRICE_DESC)
        assertEquals(listOf("p3", "p2"), viewModel.uiState.value.properties.map { it.localId })

        viewModel.onStatusFilterChange(PropertyStatusFilter.OCCUPIED)
        assertEquals(listOf("p1"), viewModel.uiState.value.properties.map { it.localId })

        viewModel.onQueryChange("no existe")
        assertTrue(viewModel.uiState.value.properties.isEmpty())
        assertTrue(viewModel.uiState.value.hasAnyData)
        assertTrue(viewModel.uiState.value.hasActiveFilters)

        viewModel.clearFilters()
        assertEquals("", viewModel.uiState.value.query)
        assertEquals(PropertyStatusFilter.ALL, viewModel.uiState.value.statusFilter)
        assertNull(viewModel.uiState.value.kindFilter)
        assertEquals(3, viewModel.uiState.value.properties.size)
    }

    @Test
    fun `sin datos hasAnyData es falso`() = runTest {
        val viewModel = viewModel(FakePropertyRepository())

        assertFalse(viewModel.uiState.value.hasAnyData)
        assertTrue(viewModel.uiState.value.properties.isEmpty())
    }

    @Test
    fun `validar formulario no llama al repositorio y guardar crea borrador`() = runTest {
        val repository = FakePropertyRepository()
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(
            PropertyForm(name = " ", surface = "12.345", price = "abc"),
        )
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        assertTrue(viewModel.uiState.value.nameError)
        assertTrue(viewModel.uiState.value.surfaceError)
        assertTrue(viewModel.uiState.value.priceError)

        viewModel.onFormChange(
            PropertyForm(
                name = "Depto Centro",
                kind = PropertyKind.OFFICE.wire,
                surface = "55.50",
                price = "1500000.00",
                city = "Asunción",
            ),
        )
        viewModel.submit()

        val draft = repository.created.single()
        assertEquals("Depto Centro", draft.name)
        assertEquals(PropertyKind.OFFICE, draft.type)
        assertEquals("55.50", draft.surface)
        assertEquals("1500000.00", draft.price)
        assertFalse(viewModel.uiState.value.formVisible)
        assertNull(viewModel.uiState.value.editingLocalId)
    }

    @Test
    fun `el formulario sobrevive a process death con SavedStateHandle`() = runTest {
        val repository = FakePropertyRepository()
        val handle = SavedStateHandle()
        val first = viewModel(repository, handle = handle)
        first.openCreateForm()
        first.onFormChange(PropertyForm(name = "Borrador", kind = PropertyKind.GARAGE.wire, price = "100.00"))

        val recreated = viewModel(repository, handle = handle)

        assertTrue(recreated.uiState.value.formVisible)
        assertEquals("Borrador", recreated.uiState.value.form.name)
        assertEquals(PropertyKind.GARAGE.wire, recreated.uiState.value.form.kind)
        assertEquals("100.00", recreated.uiState.value.form.price)
    }

    @Test
    fun `el colaborador sin property_write no puede crear ni guardar`() = runTest {
        val repository = FakePropertyRepository(listOf(sampleProperty(localId = "p1")))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.openCreateForm()
        viewModel.onFormChange(PropertyForm(name = "No permitida"))
        viewModel.submit()

        assertFalse(viewModel.uiState.value.canWrite)
        assertFalse(viewModel.uiState.value.formVisible)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `detalle permite editar y eliminar propiedad`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5, name = "Original", syncStatus = SyncStatus.SYNCED)
        val repository = FakePropertyRepository(listOf(property))
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        assertEquals("Original", viewModel.uiState.value.detail?.name)

        viewModel.openEditForm(property)
        assertEquals("Original", viewModel.uiState.value.form.name)
        viewModel.onFormChange(viewModel.uiState.value.form.copy(name = "Renombrada"))
        viewModel.submit()

        assertEquals("p1", repository.updated.single().first)
        assertEquals("Renombrada", repository.updated.single().second.name)

        viewModel.openDetail("p1")
        viewModel.deleteProperty("p1")

        assertEquals(listOf("p1"), repository.deleted)
        assertNull(viewModel.uiState.value.detailLocalId)
    }

    @Test
    fun `conflicto de sync se muestra y reintentar lo notifica al repositorio`() = runTest {
        val conflicted = sampleProperty(localId = "p1", syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakePropertyRepository(listOf(conflicted))
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        assertEquals(SyncStatus.FAILED_CONFLICT, viewModel.uiState.value.detail?.syncStatus)

        viewModel.retryConflict("p1")

        assertEquals(listOf("p1"), repository.retried)
        assertEquals(SyncStatus.PENDING_CREATE, viewModel.uiState.value.detail?.syncStatus)
    }

    @Test
    fun `error del repositorio queda en el estado`() = runTest {
        val repository = FakePropertyRepository()
        repository.createResult = Result.failure(ApiFailure.Conflict("Nombre duplicado", "CONFLICT"))
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(PropertyForm(name = "Duplicada"))
        viewModel.submit()

        val error = viewModel.uiState.value.error
        assertTrue(error is ApiFailure.Conflict)
        assertTrue(viewModel.uiState.value.formVisible)
        assertFalse(viewModel.uiState.value.saving)
    }

    @Test
    fun `un guardado en curso bloquea cerrar o abrir otro formulario`() = runTest {
        val repository = FakePropertyRepository()
        val gate = CompletableDeferred<Unit>()
        repository.createGate = gate
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(PropertyForm(name = "Original"))
        viewModel.submit()
        assertTrue(viewModel.uiState.value.saving)

        viewModel.closeForm()
        viewModel.openCreateForm()

        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals("Original", viewModel.uiState.value.form.name)

        gate.complete(Unit)

        assertFalse(viewModel.uiState.value.formVisible)
        assertFalse(viewModel.uiState.value.saving)
        assertEquals(1, repository.created.size)
    }

    @Test
    fun `abre el detalle cuando la ruta trae openLocalId`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5, name = "Depto Centro")
        val repository = FakePropertyRepository(listOf(property))
        val handle = SavedStateHandle(mapOf("openLocalId" to "p1"))

        val viewModel = viewModel(repository, handle = handle)

        assertEquals("p1", viewModel.uiState.value.detailLocalId)
        assertEquals("Depto Centro", viewModel.uiState.value.detail?.name)
        assertNull(handle.get<String>("openLocalId"))
    }

    @Test
    fun `resuelve openServerId contra el cache local para abrir el detalle`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5, name = "Depto Centro")
        val repository = FakePropertyRepository(listOf(property))
        val handle = SavedStateHandle(mapOf("openLocalId" to "remote-5", "openServerId" to 5))

        val viewModel = viewModel(repository, handle = handle)

        assertEquals("p1", viewModel.uiState.value.detailLocalId)
        assertEquals("Depto Centro", viewModel.uiState.value.detail?.name)
        assertNull(handle.get<Int>("openServerId"))
    }

    @Test
    fun `un borrado en curso bloquea abrir o cerrar otro detalle`() = runTest {
        val p1 = sampleProperty(localId = "p1", serverId = 1, name = "Uno")
        val p2 = sampleProperty(localId = "p2", serverId = 2, name = "Dos")
        val repository = FakePropertyRepository(listOf(p1, p2))
        val gate = CompletableDeferred<Unit>()
        repository.deleteGate = gate
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.deleteProperty("p1")
        assertTrue(viewModel.uiState.value.deleting)

        viewModel.openDetail("p2")
        viewModel.closeDetail()

        assertEquals("p1", viewModel.uiState.value.detailLocalId)

        gate.complete(Unit)

        assertFalse(viewModel.uiState.value.deleting)
        assertNull(viewModel.uiState.value.detailLocalId)
    }

    @Test
    fun `expone el simbolo de moneda de la organizacion`() = runTest {
        val realm = FakeRealmRepository(
            organization = sampleOrganization().copy(currency = "USD", currencySymbol = "\$"),
        )
        val viewModel = viewModel(realmRepository = realm)

        assertEquals("\$", viewModel.uiState.value.currencySymbol)
    }

    @Test
    fun `guardar y eliminar propiedades emiten confirmaciones consumibles`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5, name = "Original")
        val repository = FakePropertyRepository(listOf(property))
        val viewModel = viewModel(repository)

        viewModel.openEditForm(property)
        viewModel.onFormChange(viewModel.uiState.value.form.copy(name = "Renombrada"))
        viewModel.submit()

        assertTrue(viewModel.uiState.value.saved)
        viewModel.consumeSaved()
        assertFalse(viewModel.uiState.value.saved)

        viewModel.openDetail("p1")
        viewModel.deleteProperty("p1")

        assertTrue(viewModel.uiState.value.deleted)
        viewModel.consumeDeleted()
        assertFalse(viewModel.uiState.value.deleted)
    }

    @Test
    fun `descartar cambio local lo delega al repositorio y refresca el estado`() = runTest {
        val conflicted = sampleProperty(
            localId = "p1",
            serverId = 5,
            syncStatus = SyncStatus.FAILED_CONFLICT,
        )
        val repository = FakePropertyRepository(listOf(conflicted))
        val viewModel = viewModel(repository)
        viewModel.openDetail("p1")

        viewModel.discardLocalChange("p1")

        assertEquals(listOf("p1"), repository.discarded)
        assertEquals(SyncStatus.SYNCED, viewModel.uiState.value.detail?.syncStatus)
    }

    @Test
    fun `descartar sin permiso de escritura no llama al repositorio`() = runTest {
        val conflicted = sampleProperty(localId = "p1", serverId = 5, syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakePropertyRepository(listOf(conflicted))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.discardLocalChange("p1")

        assertTrue(repository.discarded.isEmpty())
    }

    @Test
    fun `fallo al descartar cambio local queda en el estado`() = runTest {
        val conflicted = sampleProperty(localId = "p1", serverId = 5, syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakePropertyRepository(listOf(conflicted))
        repository.discardResult = Result.failure(ApiFailure.Server(503, "Temporal"))
        val viewModel = viewModel(repository)
        viewModel.openDetail("p1")

        viewModel.discardLocalChange("p1")

        assertTrue(viewModel.uiState.value.error is ApiFailure.Server)
    }

    @Test
    fun `delete-check bloqueado muestra dependencias e impide confirmar`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5)
        val repository = FakePropertyRepository(listOf(property))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "property",
                id = 5,
                name = property.name,
                blocked = true,
                reason = "La propiedad está asignada a un inquilino.",
                counts = mapOf("tenant_assignments" to 2, "active_tenants" to 1),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.requestDelete("p1")

        val state = viewModel.uiState.value
        assertEquals(listOf(5), repository.deleteCheckCalls)
        assertTrue(state.deleteCheckVisible)
        assertFalse(state.deleteCheckLoading)
        assertTrue(state.deleteCheck?.blocked == true)
        assertEquals(2, state.deleteCheck?.counts?.get("tenant_assignments"))
        assertEquals(1, state.deleteCheck?.counts?.get("active_tenants"))

        viewModel.confirmDelete()

        assertTrue(repository.deleted.isEmpty())
        assertTrue(viewModel.uiState.value.deleteCheckVisible)
    }

    @Test
    fun `delete-check permitido confirma y elimina`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5)
        val repository = FakePropertyRepository(listOf(property))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "property",
                id = 5,
                name = property.name,
                blocked = false,
                counts = mapOf("tenant_assignments" to 0, "active_tenants" to 0),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.requestDelete("p1")
        viewModel.confirmDelete()

        assertEquals(listOf("p1"), repository.deleted)
        assertFalse(viewModel.uiState.value.deleteCheckVisible)
        assertTrue(viewModel.uiState.value.deleted)
    }

    @Test
    fun `delete-check offline informa el error y no bloquea el borrado local`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5)
        val repository = FakePropertyRepository(listOf(property))
        repository.deleteCheckResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.requestDelete("p1")

        val state = viewModel.uiState.value
        assertTrue(state.deleteCheckVisible)
        assertFalse(state.deleteCheckLoading)
        assertNull(state.deleteCheck)
        assertTrue(state.deleteCheckError is ApiFailure.Network)

        viewModel.confirmDelete()

        assertEquals(listOf("p1"), repository.deleted)
    }

    @Test
    fun `borrar propiedad sin server id no consulta delete-check`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = null)
        val repository = FakePropertyRepository(listOf(property))
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.requestDelete("p1")

        assertTrue(repository.deleteCheckCalls.isEmpty())
        assertTrue(viewModel.uiState.value.deleteCheckVisible)
        assertFalse(viewModel.uiState.value.deleteCheckLoading)

        viewModel.confirmDelete()

        assertEquals(listOf("p1"), repository.deleted)
    }

    @Test
    fun `aviso de duplicado en alta pide confirmacion y luego guarda`() = runTest {
        val repository = FakePropertyRepository()
        repository.duplicateWarningResult = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 2, name = "Casa 1")),
            message = "Ya existe una propiedad con el mismo nombre: Casa 1.",
        )
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(PropertyForm(name = "Casa 1"))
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
    fun `editar propiedad con nombre cambiado limpia el aviso de duplicado`() = runTest {
        val property = sampleProperty(localId = "p1", serverId = 5, name = "Casa 1")
        val repository = FakePropertyRepository(listOf(property))
        repository.duplicateWarningResult = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 2, name = "Casa 1")),
            message = "Ya existe una propiedad con el mismo nombre: Casa 1.",
        )
        val viewModel = viewModel(repository)

        viewModel.openEditForm(property)
        viewModel.submit()
        assertEquals(
            repository.duplicateWarningResult,
            viewModel.uiState.value.duplicateWarning,
        )
        assertTrue(repository.updated.isEmpty())

        viewModel.onFormChange(PropertyForm(name = "Casa 2"))
        assertNull(viewModel.uiState.value.duplicateWarning)
        repository.duplicateWarningResult = null

        viewModel.submit()
        assertEquals(1, repository.updated.size)
    }

    @Test
    fun `filtra por edificio y piso y valida longitud de floor`() = runTest {
        val buildingA = sampleProperty(localId = "b1", serverId = 10, name = "Torre A", type = PropertyKind.BUILDING)
        val buildingB = sampleProperty(localId = "b2", serverId = 20, name = "Torre B", type = PropertyKind.BUILDING)
        val unitA1 = sampleProperty(localId = "u1", serverId = 101, name = "Depto 1A").copy(parentId = 10, floor = "1")
        val unitA2 = sampleProperty(localId = "u2", serverId = 102, name = "Depto 2A").copy(parentId = 10, floor = "2")
        val unitB1 = sampleProperty(localId = "u3", serverId = 201, name = "Depto 1B").copy(parentId = 20, floor = "1")
        val repository = FakePropertyRepository(listOf(buildingA, buildingB, unitA1, unitA2, unitB1))
        val viewModel = viewModel(repository)

        assertEquals(2, viewModel.uiState.value.buildings.size)
        assertEquals(listOf("1", "2"), viewModel.uiState.value.availableFloors)

        viewModel.onBuildingFilterChange(10)
        assertEquals(listOf("u1", "u2"), viewModel.uiState.value.properties.map { it.localId })
        assertTrue(viewModel.uiState.value.hasActiveFilters)

        viewModel.onFloorFilterChange("2")
        assertEquals(listOf("u2"), viewModel.uiState.value.properties.map { it.localId })

        viewModel.clearFilters()
        assertFalse(viewModel.uiState.value.hasActiveFilters)
        assertEquals(5, viewModel.uiState.value.properties.size)

        viewModel.openCreateForm()
        viewModel.onFormChange(
            PropertyForm(name = "Depto largo", floor = "x".repeat(41))
                .withParentBuilding(buildingA.copy(street1 = "Av. España")),
        )
        assertEquals(10, viewModel.uiState.value.form.parentId)
        assertEquals("Av. España", viewModel.uiState.value.form.street1)

        viewModel.submit()
        assertTrue(viewModel.uiState.value.floorError)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `openDuplicateForm abre formulario nuevo prellenado sin editingLocalId ni nombre`() = runTest {
        val original = sampleProperty(localId = "p1", serverId = 5, name = "Depto 1A").copy(
            parentId = 10,
            floor = "1",
            surface = "55.00",
            price = "1800000.00",
            street1 = "Av. España 123",
            city = "Asunción",
            country = "Paraguay",
        )
        val repository = FakePropertyRepository(listOf(original))
        val viewModel = viewModel(repository)

        viewModel.openDetail("p1")
        viewModel.openDuplicateForm(original)

        val state = viewModel.uiState.value
        assertTrue(state.formVisible)
        assertNull(state.editingLocalId)
        assertNull(state.detailLocalId)
        assertEquals("", state.form.name)
        assertEquals(10, state.form.parentId)
        assertEquals("1", state.form.floor)
        assertEquals("55.00", state.form.surface)
        assertEquals("1800000.00", state.form.price)
        assertEquals("Av. España 123", state.form.street1)
        assertEquals("Asunción", state.form.city)

        viewModel.onFormChange(state.form.copy(name = "Depto 1B"))
        viewModel.submit()
        assertEquals(1, repository.created.size)
        assertTrue(repository.updated.isEmpty())
        assertEquals("Depto 1B", repository.created.single().name)
        assertEquals(10, repository.created.single().parentId)
    }
}
