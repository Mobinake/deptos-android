package com.deptos.android.feature.search

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.testing.FakeSearchRepository
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleProperty
import com.deptos.android.testing.sampleTenant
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
class SearchViewModelTest {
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
        repository: FakeSearchRepository,
        handle: SavedStateHandle = SavedStateHandle(),
    ) = SearchViewModel(repository = repository, savedStateHandle = handle)

    @Test
    fun `la consulta persiste en SavedStateHandle y se restaura`() = runTest {
        val repository = FakeSearchRepository()
        val handle = SavedStateHandle()
        val first = viewModel(repository, handle)

        first.onQueryChange("depto")

        assertEquals("depto", handle.get<String>("search_query"))
        assertEquals("depto", first.uiState.value.query)
        assertTrue(repository.observedQueries.contains("depto"))

        val recreated = viewModel(repository, handle)

        assertEquals("depto", recreated.uiState.value.query)
        assertEquals("depto", repository.observedQueries.last())
    }

    @Test
    fun `muestra resultados locales en vivo mientras se escribe`() = runTest {
        val local = SearchResults(
            properties = listOf(sampleProperty(localId = "p1", name = "Depto Centro")),
            leases = listOf(sampleLease(localId = "l1", name = "Mensual")),
            tenants = listOf(sampleTenant(localId = "t1", name = "Ana")),
        )
        val repository = FakeSearchRepository(initialLocal = local)
        val vm = viewModel(repository)

        vm.onQueryChange("cen")

        val state = vm.uiState.value
        assertEquals(listOf("p1"), state.results.properties.map { it.localId })
        assertEquals(listOf("l1"), state.results.leases.map { it.localId })
        assertEquals(listOf("t1"), state.results.tenants.map { it.localId })
        assertNull(state.remoteResults)

        repository.setLocal(SearchResults(properties = listOf(sampleProperty(localId = "p2"))))
        assertEquals(listOf("p2"), vm.uiState.value.localResults.properties.map { it.localId })
    }

    @Test
    fun `buscar combina resultados del servidor y limpia el error`() = runTest {
        val remote = SearchResults(
            properties = listOf(sampleProperty(localId = "rp1", name = "Remoto")),
        )
        val repository = FakeSearchRepository(
            initialLocal = SearchResults(tenants = listOf(sampleTenant(localId = "lt1"))),
        ).apply { remoteResult = Result.success(remote) }
        val vm = viewModel(repository)

        vm.onQueryChange("depto")
        vm.submitSearch()

        assertEquals(listOf("depto"), repository.remoteCalls)
        val state = vm.uiState.value
        assertFalse(state.loadingRemote)
        assertNull(state.error)
        assertEquals(listOf("rp1"), state.results.properties.map { it.localId })
        assertEquals(state.results, state.remoteResults)
    }

    @Test
    fun `error remoto queda en el estado y escribir de nuevo lo limpia`() = runTest {
        val repository = FakeSearchRepository().apply {
            remoteResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        }
        val vm = viewModel(repository)

        vm.onQueryChange("depto")
        vm.submitSearch()

        assertTrue(vm.uiState.value.error is ApiFailure.Network)
        assertFalse(vm.uiState.value.loadingRemote)
        assertNull(vm.uiState.value.remoteResults)

        vm.onQueryChange("depto 2")

        assertNull(vm.uiState.value.error)
        assertNull(vm.uiState.value.remoteResults)
    }

    @Test
    fun `limpiar consulta cancela busqueda remota y vuelve al estado inicial`() = runTest {
        val repository = FakeSearchRepository().apply {
            remoteResult = Result.success(
                SearchResults(properties = listOf(sampleProperty(localId = "rp", name = "Remoto"))),
            )
        }
        val vm = viewModel(repository)

        vm.onQueryChange("depto")
        vm.submitSearch()
        assertTrue(vm.uiState.value.isRemote)

        vm.clearQuery()

        val state = vm.uiState.value
        assertEquals("", state.query)
        assertNull(state.remoteResults)
        assertFalse(state.loadingRemote)
        assertNull(state.error)
        assertEquals("", repository.observedQueries.last())
    }

    @Test
    fun `chip de categoria filtra resultados visibles y persiste`() = runTest {
        val local = SearchResults(
            properties = listOf(sampleProperty(localId = "p1")),
            leases = listOf(sampleLease(localId = "l1")),
            tenants = listOf(sampleTenant(localId = "t1")),
        )
        val repository = FakeSearchRepository(initialLocal = local)
        val handle = SavedStateHandle()
        val vm = viewModel(repository, handle)

        vm.onQueryChange("cen")
        vm.onCategoryChange(SearchCategory.TENANTS)

        val filtered = vm.uiState.value.visibleResults
        assertTrue(filtered.properties.isEmpty())
        assertTrue(filtered.leases.isEmpty())
        assertEquals(listOf("t1"), filtered.tenants.map { it.localId })
        assertEquals("TENANTS", handle.get<String>("search_category"))

        val recreated = viewModel(repository, handle)
        assertEquals(SearchCategory.TENANTS, recreated.uiState.value.category)

        recreated.onCategoryChange(SearchCategory.ALL)
        assertEquals(local, recreated.uiState.value.visibleResults)
    }

    @Test
    fun `guardar busquedas recientes deduplica y persiste`() = runTest {
        val repository = FakeSearchRepository()
        val handle = SavedStateHandle()
        val vm = viewModel(repository, handle)

        vm.onQueryChange("depto")
        vm.submitSearch()
        vm.onQueryChange("casa")
        vm.submitSearch()
        vm.onQueryChange("DEPTO")
        vm.submitSearch()

        assertEquals(listOf("DEPTO", "casa"), vm.uiState.value.recentQueries)

        val recreated = viewModel(repository, handle)
        assertEquals(listOf("DEPTO", "casa"), recreated.uiState.value.recentQueries)
    }

    @Test
    fun `una nueva consulta cancela la busqueda remota anterior`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeSearchRepository().apply {
            remoteGate = gate
            remoteResult = Result.success(
                SearchResults(properties = listOf(sampleProperty(localId = "rp", name = "Remoto"))),
            )
        }
        val vm = viewModel(repository)

        vm.onQueryChange("uno")
        vm.submitSearch()
        assertTrue(vm.uiState.value.loadingRemote)
        vm.onQueryChange("dos")
        assertFalse(vm.uiState.value.loadingRemote)
        vm.submitSearch()
        gate.complete(Unit)

        assertEquals(listOf("uno", "dos"), repository.remoteCalls)
        assertEquals("dos", vm.uiState.value.query)
        assertEquals(listOf("rp"), vm.uiState.value.remoteResults?.properties?.map { it.localId })
    }
}
