package com.deptos.android.feature.help

import com.deptos.android.core.datastore.FirstStepsStorage
import com.deptos.android.testing.FakeLeaseRepository
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeRentRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleProperty
import com.deptos.android.testing.sampleRentSummary
import com.deptos.android.testing.sampleTenant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
class HelpViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class MemoryFirstStepsStorage(initial: Boolean = false) : FirstStepsStorage {
        private val state = MutableStateFlow(initial)

        val lastCollapsed: Boolean get() = state.value

        override val collapsed: Flow<Boolean> = state

        override suspend fun setCollapsed(collapsed: Boolean) {
            state.value = collapsed
        }
    }

    private fun viewModel(
        realm: FakeRealmRepository = FakeRealmRepository(),
        leases: FakeLeaseRepository = FakeLeaseRepository(),
        properties: FakePropertyRepository = FakePropertyRepository(),
        tenants: FakeTenantRepository = FakeTenantRepository(),
        rents: FakeRentRepository = FakeRentRepository(),
        storage: MemoryFirstStepsStorage = MemoryFirstStepsStorage(),
    ) = HelpViewModel(
        realmRepository = realm,
        leaseRepository = leases,
        propertyRepository = properties,
        tenantRepository = tenants,
        rentRepository = rents,
        firstStepsStorage = storage,
    )

    private fun currentTerm(): Long {
        val today = LocalDate.now()
        return today.year * 1_000_000L + today.monthValue * 10_000L
    }

    private fun partialViewModel(
        leases: FakeLeaseRepository = FakeLeaseRepository(),
        properties: FakePropertyRepository = FakePropertyRepository(),
        tenants: FakeTenantRepository = FakeTenantRepository(),
        rents: FakeRentRepository = FakeRentRepository(),
        storage: MemoryFirstStepsStorage = MemoryFirstStepsStorage(),
    ) = viewModel(
        realm = FakeRealmRepository(),
        leases = leases,
        properties = properties,
        tenants = tenants,
        rents = rents,
        storage = storage,
    )

    @Test
    fun `marca los cinco pasos con los datos reales de los repositorios`() = runTest {
        val vm = partialViewModel(
            leases = FakeLeaseRepository(listOf(sampleLease())),
            properties = FakePropertyRepository(listOf(sampleProperty())),
            tenants = FakeTenantRepository(listOf(sampleTenant())),
            rents = FakeRentRepository(initialSummaries = listOf(sampleRentSummary(term = currentTerm()))),
        )

        val state = vm.uiState.value
        assertEquals(5, state.steps.size)
        assertTrue(state.steps.all { it.completed })
        assertEquals(5, state.completedCount)
        assertEquals(5, state.totalCount)
        assertEquals(1f, state.progress, 0.0001f)
        assertFalse(state.loading)
    }

    @Test
    fun `el progreso parcial refleja solo los modulos con datos`() = runTest {
        val vm = partialViewModel()

        val state = vm.uiState.value
        assertEquals(HelpStep.entries.toList(), state.steps.map { it.step })
        assertTrue(state.steps.first { it.step == HelpStep.ORGANIZATION }.completed)
        assertTrue(state.steps.filter { it.step != HelpStep.ORGANIZATION }.none { it.completed })
        assertEquals(1, state.completedCount)
        assertEquals(0.2f, state.progress, 0.0001f)
    }

    @Test
    fun `alquileres de otro mes no completan el paso`() = runTest {
        val today = LocalDate.now()
        val previousMonth = today.minusMonths(1)
        val previousTerm = previousMonth.year * 1_000_000L + previousMonth.monthValue * 10_000L
        val vm = partialViewModel(
            rents = FakeRentRepository(initialSummaries = listOf(sampleRentSummary(term = previousTerm))),
        )

        val rentsStep = vm.uiState.value.steps.first { it.step == HelpStep.RENTS }
        assertFalse(rentsStep.completed)
        assertEquals(1, vm.uiState.value.completedCount)
    }

    @Test
    fun `el estado de colapso se persiste entre sesiones`() = runTest {
        val storage = MemoryFirstStepsStorage(initial = false)
        val first = partialViewModel(storage = storage)
        assertFalse(first.uiState.value.collapsed)

        first.toggleCollapsed()
        assertTrue(first.uiState.value.collapsed)
        assertTrue(storage.lastCollapsed)

        val second = partialViewModel(storage = storage)
        assertTrue(second.uiState.value.collapsed)

        second.toggleCollapsed()
        assertFalse(second.uiState.value.collapsed)
        assertFalse(storage.lastCollapsed)
    }

    @Test
    fun `firstStepsProgress evalua cada paso del dominio`() {
        val empty = firstStepsProgress(
            FirstStepsSnapshot(
                hasOrganization = false,
                hasLeaseTemplate = false,
                hasProperty = false,
                hasTenant = false,
                hasRent = false,
            ),
        )
        assertTrue(empty.none { it.completed })

        val complete = firstStepsProgress(
            FirstStepsSnapshot(
                hasOrganization = true,
                hasLeaseTemplate = true,
                hasProperty = true,
                hasTenant = true,
                hasRent = true,
            ),
        )
        assertTrue(complete.all { it.completed })
        assertEquals(HelpStep.entries.toList(), complete.map { it.step })
    }
}
