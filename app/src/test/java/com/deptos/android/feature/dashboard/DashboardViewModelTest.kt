package com.deptos.android.feature.dashboard

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.Organization
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeDashboardRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeSearchRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.sampleSummary
import com.deptos.android.testing.sampleTenant
import com.deptos.android.testing.sampleTodos
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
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
class DashboardViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val endDate = LocalDate.now(ZoneOffset.UTC).plusDays(2).toString()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun contract(
        localId: String? = "local-21",
        tenantName: String = "Inquilino Centro",
    ) = ContractNearRenewal(
        tenantServerId = 21,
        tenantLocalId = localId,
        tenantName = tenantName,
        reference = "REF-21",
        endDate = endDate,
        daysRemaining = 2,
        propertyNames = listOf("Depto Centro"),
    )

    private fun viewModel(
        searchRepository: FakeSearchRepository,
        tenantRepository: FakeTenantRepository,
        state: SessionState = SessionState.LoggedIn(ownerUser()),
        gateway: FakeAuthGateway? = null,
        dashboardRepository: FakeDashboardRepository = FakeDashboardRepository(),
        realmRepository: FakeRealmRepository = FakeRealmRepository(),
    ) = DashboardViewModel(
        searchRepository = searchRepository,
        tenantRepository = tenantRepository,
        dashboardRepository = dashboardRepository,
        realmRepository = realmRepository,
        auth = gateway ?: FakeAuthGateway(initialState = state),
    )

    @Test
    fun `observa contratos proximos a vencer desde Room`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants)

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertEquals(1, state.contracts.size)
        assertEquals("Inquilino Centro", state.contracts.single().tenantName)
        assertEquals(2, state.contracts.single().daysRemaining)
        assertTrue(state.canWrite)
    }

    @Test
    fun `renovar exige confirmacion y al confirmar renueva el inquilino`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())
        assertEquals("local-21", vm.uiState.value.pendingRenew?.tenantLocalId)
        assertTrue(tenants.renewed.isEmpty())

        vm.confirmRenew()

        assertEquals(listOf("local-21"), tenants.renewed)
        val state = vm.uiState.value
        assertNull(state.pendingRenew)
        assertFalse(state.renewing)
        assertNull(state.error)
        assertEquals("Inquilino Centro", state.renewedTenantName)
    }

    @Test
    fun `cancelar la confirmacion no renueva`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.cancelRenew()

        assertNull(vm.uiState.value.pendingRenew)
        assertTrue(tenants.renewed.isEmpty())
    }

    @Test
    fun `error 409 al renovar queda en el estado`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        tenants.renewResult = Result.failure(
            ApiFailure.Conflict("El inquilino está terminado", "TENANT_TERMINATED"),
        )
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.confirmRenew()

        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Conflict)
        assertEquals("TENANT_TERMINATED", (error as ApiFailure.Conflict).code)
        assertFalse(vm.uiState.value.renewing)
        assertNull(vm.uiState.value.renewedTenantName)
    }

    @Test
    fun `no ofrece renovar sin inquilino cacheado y confirmar no llama al repositorio`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = null)))
        val tenants = FakeTenantRepository()
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())

        assertNull(vm.uiState.value.pendingRenew)
        vm.confirmRenew()
        assertTrue(tenants.renewed.isEmpty())
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `refrescar llama al endpoint y actualiza la lista`() = runTest {
        val initial = listOf(contract())
        val fresh = listOf(contract(localId = "local-33", tenantName = "Fresco"))
        val search = FakeSearchRepository(initialNear = initial)
        search.refreshResult = Result.success(fresh)
        val tenants = FakeTenantRepository()
        val vm = viewModel(search, tenants)

        vm.refresh()

        assertEquals(listOf(7), search.refreshCalls)
        assertFalse(vm.uiState.value.refreshing)
        assertNull(vm.uiState.value.error)
        assertEquals(listOf("Fresco"), vm.uiState.value.contracts.map { it.tenantName })
    }

    @Test
    fun `refrescar con error de red conserva la lista local`() = runTest {
        val initial = listOf(contract())
        val search = FakeSearchRepository(initialNear = initial)
        search.refreshResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val tenants = FakeTenantRepository()
        val vm = viewModel(search, tenants)

        vm.refresh()

        assertEquals(listOf(7), search.refreshCalls)
        assertFalse(vm.uiState.value.refreshing)
        assertTrue(vm.uiState.value.error is ApiFailure.Network)
        assertEquals(initial, vm.uiState.value.contracts)
    }

    @Test
    fun `el colaborador sin tenant_write no puede renovar`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants, SessionState.LoggedIn(collaboratorUser()))

        vm.requestRenew(vm.uiState.value.contracts.single())

        assertNull(vm.uiState.value.pendingRenew)
        assertFalse(vm.uiState.value.canWrite)
    }

    @Test
    fun `ver ficha abre el inquilino del contrato por local_id`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = "local-21")))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants)

        vm.openTenant(vm.uiState.value.contracts.single())

        assertEquals("local-21", vm.uiState.value.openTenantRequest?.localId)
        vm.consumeOpenTenant()
        assertNull(vm.uiState.value.openTenantRequest)
    }

    @Test
    fun `ver ficha resuelve server_id contra el cache local`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = null)))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val vm = viewModel(search, tenants)

        vm.openTenant(vm.uiState.value.contracts.single())

        val request = vm.uiState.value.openTenantRequest
        assertEquals("local-21", request?.localId)
        assertEquals(21, request?.serverId)
    }

    @Test
    fun `ver ficha sin inquilino local abre la lista de inquilinos`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = null)))
        val tenants = FakeTenantRepository()
        val vm = viewModel(search, tenants)

        vm.openTenant(vm.uiState.value.contracts.single())

        val request = vm.uiState.value.openTenantRequest
        assertTrue(request != null)
        assertNull(request?.localId)
        assertEquals(21, request?.serverId)
    }

    @Test
    fun `ver ficha cancela el lookup anterior cuando se elige otro contrato`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = null)))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val gate = CompletableDeferred<Unit>()
        tenants.findGate = gate
        val vm = viewModel(search, tenants)

        vm.openTenant(contract(localId = null))
        val second = ContractNearRenewal(
            tenantServerId = 22,
            tenantLocalId = "local-22",
            tenantName = "Otro",
            reference = "REF-22",
            endDate = endDate,
            daysRemaining = 2,
            propertyNames = listOf("Depto Norte"),
        )
        vm.openTenant(second)
        assertEquals("local-22", vm.uiState.value.openTenantRequest?.localId)
        gate.complete(Unit)

        val request = vm.uiState.value.openTenantRequest
        assertEquals("local-22", request?.localId)
        assertNull(request?.serverId)
    }

    @Test
    fun `ver ficha limpia el request previo cuando se elige otro contrato por server_id`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract(localId = "local-21")))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-22", serverId = 22)))
        val gate = CompletableDeferred<Unit>()
        tenants.findGate = gate
        val vm = viewModel(search, tenants)

        vm.openTenant(contract(localId = "local-21"))
        assertEquals("local-21", vm.uiState.value.openTenantRequest?.localId)

        val second = ContractNearRenewal(
            tenantServerId = 22,
            tenantLocalId = null,
            tenantName = "Otro",
            reference = "REF-22",
            endDate = endDate,
            daysRemaining = 2,
            propertyNames = listOf("Depto Norte"),
        )
        vm.openTenant(second)
        assertNull(vm.uiState.value.openTenantRequest)
        vm.consumeOpenTenant()
        assertNull(vm.uiState.value.openTenantRequest)

        vm.openTenant(second)
        gate.complete(Unit)

        val request = vm.uiState.value.openTenantRequest
        assertEquals("local-22", request?.localId)
        assertEquals(22, request?.serverId)
    }

    @Test
    fun `reintento de renovacion tras error de red vuelve a llamar al repositorio`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        tenants.renewResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.confirmRenew()
        assertTrue(vm.uiState.value.error is ApiFailure.Network)

        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.confirmRenew()

        assertEquals(listOf("local-21", "local-21"), tenants.renewed)

        tenants.renewResult = null
        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.confirmRenew()

        assertEquals(3, tenants.renewed.size)
        assertEquals("Inquilino Centro", vm.uiState.value.renewedTenantName)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `refresco exitoso no limpia el error de renovacion pendiente`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        tenants.renewResult = Result.failure(
            ApiFailure.Conflict("El inquilino está terminado", "TENANT_TERMINATED"),
        )
        val vm = viewModel(search, tenants)

        vm.requestRenew(vm.uiState.value.contracts.single())
        vm.confirmRenew()
        assertTrue(vm.uiState.value.renewalError is ApiFailure.Conflict)

        search.refreshResult = Result.success(
            listOf(contract(localId = "local-33", tenantName = "Fresco")),
        )
        vm.refresh()

        val state = vm.uiState.value
        assertNull(state.refreshError)
        assertTrue(state.renewalError is ApiFailure.Conflict)
        assertTrue(state.error is ApiFailure.Conflict)
        assertEquals(listOf("Fresco"), state.contracts.map { it.tenantName })
    }

    @Test
    fun `canWrite se actualiza cuando cambia el estado de auth`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository(listOf(sampleTenant(localId = "local-21", serverId = 21)))
        val gateway = FakeAuthGateway(initialState = SessionState.LoggedIn(collaboratorUser()))
        val vm = viewModel(search, tenants, gateway = gateway)
        assertFalse(vm.uiState.value.canWrite)

        gateway.setState(SessionState.LoggedIn(ownerUser()))
        assertTrue(vm.uiState.value.canWrite)

        gateway.setState(SessionState.LoggedOut)
        assertFalse(vm.uiState.value.canWrite)
    }

    @Test
    fun `expone resumen todos y pendientes offline desde el cache del repositorio`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository()
        val dashboard = FakeDashboardRepository(
            initialSummary = sampleSummary(total = 4, occupied = 3, vacant = 1, occupancyRate = "75.00"),
            initialTodos = sampleTodos(),
            initialPendingOps = 2,
        )
        val vm = viewModel(search, tenants, dashboardRepository = dashboard)

        val state = vm.uiState.value
        assertEquals(4, state.summary?.properties?.total)
        assertEquals("75.00", state.summary?.properties?.occupancyRate)
        assertEquals("1500000.00", state.summary?.month?.expected)
        assertFalse(state.summaryLoading)
        assertEquals(listOf("setup_contract", "setup_property", "setup_tenant", "setup_email"), state.todos.map { it.key })
        assertTrue(state.todos[2].blocked)
        assertTrue(state.todos[3].optional)
        assertTrue(state.todos[0].completed)
        assertEquals(2, state.pendingOps)
        assertEquals(listOf("Ana"), state.summary?.topDebtors?.map { it.tenantName })
    }

    @Test
    fun `refrescar ademas actualiza resumen y todos`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository()
        val dashboard = FakeDashboardRepository(
            initialSummary = sampleSummary(occupancyRate = "66.67"),
            initialTodos = sampleTodos(),
        )
        dashboard.refreshSummaryResult = Result.success(sampleSummary(occupancyRate = "75.00"))
        val vm = viewModel(search, tenants, dashboardRepository = dashboard)

        vm.refresh()

        assertEquals(listOf(7), search.refreshCalls)
        assertEquals(listOf(7), dashboard.summaryRefreshes)
        assertEquals(1, dashboard.todoRefreshes.size)
        assertFalse(vm.uiState.value.refreshing)
        assertNull(vm.uiState.value.error)
        assertEquals("75.00", vm.uiState.value.summary?.properties?.occupancyRate)
        assertEquals(listOf("Inquilino Centro"), vm.uiState.value.contracts.map { it.tenantName })
    }

    @Test
    fun `error al refrescar el resumen conserva el resumen cacheado y expone el error`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val tenants = FakeTenantRepository()
        val cached = sampleSummary(occupancyRate = "66.67")
        val dashboard = FakeDashboardRepository(initialSummary = cached, initialTodos = sampleTodos())
        dashboard.refreshSummaryResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val vm = viewModel(search, tenants, dashboardRepository = dashboard)

        vm.refresh()

        val state = vm.uiState.value
        assertTrue(state.error is ApiFailure.Network)
        assertFalse(state.refreshing)
        assertEquals(cached, state.summary)
        assertEquals(4, state.todos.size)
    }

    @Test
    fun `el indicador de pendientes se actualiza con el flujo de operaciones`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val dashboard = FakeDashboardRepository(initialPendingOps = 0)
        val vm = viewModel(search, FakeTenantRepository(), dashboardRepository = dashboard)
        assertEquals(0, vm.uiState.value.pendingOps)

        dashboard.setPendingOps(3)
        assertEquals(3, vm.uiState.value.pendingOps)

        dashboard.setPendingOps(0)
        assertEquals(0, vm.uiState.value.pendingOps)
    }

    @Test
    fun `fallo del refresco de todos queda expuesto como error del dashboard`() = runTest {
        val search = FakeSearchRepository(initialNear = listOf(contract()))
        val dashboard = FakeDashboardRepository(initialTodos = sampleTodos())
        dashboard.refreshTodosResult = Result.failure(ApiFailure.Forbidden("Sin permiso"))
        val vm = viewModel(search, FakeTenantRepository(), dashboardRepository = dashboard)

        vm.refresh()

        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Forbidden)
        assertEquals("Sin permiso", (error as ApiFailure.Forbidden).detail)
        assertEquals(4, vm.uiState.value.todos.size)
        assertFalse(vm.uiState.value.refreshing)
    }

    @Test
    fun `observa currencySymbol de la organizacion y cae al simbolo por defecto si esta vacio`() = runTest {
        val realm = FakeRealmRepository(organization = sampleOrganization().copy(currencySymbol = "USD"))
        val vm = viewModel(
            searchRepository = FakeSearchRepository(),
            tenantRepository = FakeTenantRepository(),
            realmRepository = realm,
        )
        assertEquals("USD", vm.uiState.value.currencySymbol)
        assertEquals("USD 1.500", formatDashboardMoney("1500", vm.uiState.value.currencySymbol))

        realm.organization = sampleOrganization().copy(currencySymbol = "   ")
        realm.refresh()
        assertEquals(Organization.DEFAULT_CURRENCY_SYMBOL, vm.uiState.value.currencySymbol)
    }
}
