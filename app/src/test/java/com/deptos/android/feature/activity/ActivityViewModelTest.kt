package com.deptos.android.feature.activity

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.testing.FakeDashboardRepository
import com.deptos.android.testing.sampleActivity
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val currentYear = ActivityViewModel.currentYear()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `carga la actividad del anio actual desde cache y refresca`() = runTest {
        val cached = sampleActivity(year = currentYear, tenantName = "Cacheado")
        val repository = FakeDashboardRepository(
            initialActivity = mapOf(currentYear to cached),
        )
        repository.refreshActivityResult = Result.success(sampleActivity(year = currentYear, tenantName = "Fresco"))

        val vm = ActivityViewModel(repository)

        val state = vm.uiState.value
        assertEquals(currentYear, state.year)
        assertEquals(listOf(currentYear), repository.activityRefreshes)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertNull(state.error)
        assertEquals("Fresco", state.activity?.tenants?.single()?.tenantName)
    }

    @Test
    fun `sin red conserva la actividad cacheada y expone el error`() = runTest {
        val cached = sampleActivity(year = currentYear, tenantName = "Cacheado")
        val repository = FakeDashboardRepository(initialActivity = mapOf(currentYear to cached))
        repository.refreshActivityResult = Result.failure(ApiFailure.Network(IOException("sin red")))

        val vm = ActivityViewModel(repository)

        val state = vm.uiState.value
        assertTrue(state.error is ApiFailure.Network)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertEquals(cached, state.activity)
    }

    @Test
    fun `cambiar de anio observa y refresca el anio elegido`() = runTest {
        val repository = FakeDashboardRepository(
            initialActivity = mapOf(
                currentYear to sampleActivity(year = currentYear, tenantName = "Actual"),
                currentYear - 1 to sampleActivity(year = currentYear - 1, tenantName = "Anterior"),
            ),
        )
        val vm = ActivityViewModel(repository)
        repository.activityRefreshes.clear()
        repository.refreshActivityResult = Result.success(sampleActivity(year = currentYear - 1, tenantName = "Anterior"))

        vm.previousYear()

        val state = vm.uiState.value
        assertEquals(currentYear - 1, state.year)
        assertEquals(listOf(currentYear - 1), repository.activityRefreshes)
        assertEquals(currentYear - 1, state.activity?.year)
        assertEquals("Anterior", state.activity?.tenants?.single()?.tenantName)

        repository.refreshActivityResult = null
        vm.nextYear()

        assertEquals(currentYear, vm.uiState.value.year)
        assertEquals(currentYear, vm.uiState.value.activity?.year)
        assertTrue(repository.activityRefreshes.contains(currentYear))
    }

    @Test
    fun `el anio se limita al rango 2000 a 2100`() = runTest {
        val repository = FakeDashboardRepository()
        val vm = ActivityViewModel(repository)

        vm.selectYear(1999)

        assertEquals(ActivityViewModel.MIN_YEAR, vm.uiState.value.year)
        assertEquals(ActivityViewModel.MIN_YEAR, vm.uiState.value.activity?.year)

        vm.selectYear(2500)

        assertEquals(ActivityViewModel.MAX_YEAR, vm.uiState.value.year)
        assertEquals(ActivityViewModel.MAX_YEAR, vm.uiState.value.activity?.year)
    }

    @Test
    fun `seleccionar el mismo anio no recarga`() = runTest {
        val repository = FakeDashboardRepository()
        val vm = ActivityViewModel(repository)
        val refreshes = repository.activityRefreshes.toList()

        vm.selectYear(vm.uiState.value.year)

        assertEquals(refreshes, repository.activityRefreshes)
    }

    @Test
    fun `clearError limpia el error sin perder la actividad`() = runTest {
        val cached = sampleActivity(year = currentYear)
        val repository = FakeDashboardRepository(initialActivity = mapOf(currentYear to cached))
        repository.refreshActivityResult = Result.failure(ApiFailure.Forbidden("Sin permiso"))
        val vm = ActivityViewModel(repository)
        assertNotNull(vm.uiState.value.error)

        vm.clearError()

        assertNull(vm.uiState.value.error)
        assertEquals(cached, vm.uiState.value.activity)
    }

    @Test
    fun `refresh mientras hay una carga en curso no duplica la solicitud`() = runTest {
        val repository = FakeDashboardRepository()
        val gate = CompletableDeferred<Unit>()
        repository.refreshGate = gate
        val vm = ActivityViewModel(repository)
        assertEquals(listOf(currentYear), repository.activityRefreshes)
        assertTrue(vm.uiState.value.refreshing)

        vm.refresh()
        assertEquals(listOf(currentYear), repository.activityRefreshes)

        gate.complete(Unit)
        assertFalse(vm.uiState.value.refreshing)
        assertEquals(listOf(currentYear), repository.activityRefreshes)
    }

    @Test
    fun `cambiar de anio descarta la respuesta del anio anterior en vuelo`() = runTest {
        val repository = FakeDashboardRepository(
            initialActivity = mapOf(currentYear - 1 to sampleActivity(year = currentYear - 1, tenantName = "Anterior")),
        )
        val gate = CompletableDeferred<Unit>()
        repository.refreshGate = gate
        val vm = ActivityViewModel(repository)

        vm.previousYear()
        gate.complete(Unit)

        val state = vm.uiState.value
        assertEquals(currentYear - 1, state.year)
        assertEquals(currentYear - 1, state.activity?.year)
        assertEquals("Anterior", state.activity?.tenants?.single()?.tenantName)
        assertFalse(state.refreshing)
    }
}
