package com.deptos.android.feature.activity

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.testing.FakeExportRepository
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CsvExportViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `exportar descarga el reporte del anio elegido y expone el archivo para compartir`() = runTest {
        val repository = FakeExportRepository()
        val expected = File("/tmp/deptos-exports/settlements-2026.csv")
        repository.result = Result.success(expected)
        val vm = CsvExportViewModel(repository)

        vm.export(CsvReport.SETTLEMENTS, 2026)

        assertEquals(listOf(CsvReport.SETTLEMENTS to 2026), repository.downloads)
        val state = vm.uiState.value
        assertNull(state.exporting)
        assertNull(state.error)
        assertEquals(CsvReport.SETTLEMENTS, state.lastExported?.report)
        assertEquals(2026, state.lastExported?.year)
        assertEquals(expected, state.lastExported?.file)
    }

    @Test
    fun `los cuatro reportes usan su slug de contrato`() = runTest {
        val repository = FakeExportRepository()
        val vm = CsvExportViewModel(repository)

        vm.export(CsvReport.TENANTS_INCOMING, 2026)
        vm.onShared(true)
        vm.export(CsvReport.TENANTS_OUTGOING, 2026)
        vm.onShared(true)
        vm.export(CsvReport.SETTLEMENTS, 2026)
        vm.onShared(true)
        vm.export(CsvReport.ACCOUNTING, 2026)
        vm.onShared(true)

        assertEquals(
            listOf(
                CsvReport.TENANTS_INCOMING to 2026,
                CsvReport.TENANTS_OUTGOING to 2026,
                CsvReport.SETTLEMENTS to 2026,
                CsvReport.ACCOUNTING to 2026,
            ),
            repository.downloads,
        )
        assertEquals(
            listOf("tenants-incoming", "tenants-outgoing", "settlements", "accounting"),
            repository.downloads.map { it.first.wire },
        )
    }

    @Test
    fun `exportar mientras hay una descarga en curso no lanza otra`() = runTest {
        val repository = FakeExportRepository()
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        val vm = CsvExportViewModel(repository)

        vm.export(CsvReport.ACCOUNTING, 2026)
        assertEquals(CsvReport.ACCOUNTING, vm.uiState.value.exporting)

        vm.export(CsvReport.SETTLEMENTS, 2026)
        assertEquals(CsvReport.ACCOUNTING, vm.uiState.value.exporting)
        assertEquals(1, repository.downloads.size)

        gate.complete(Unit)

        assertNull(vm.uiState.value.exporting)
        assertEquals(listOf(CsvReport.ACCOUNTING to 2026), repository.downloads)
        assertNotNull(vm.uiState.value.lastExported)
    }

    @Test
    fun `error de descarga queda en el estado sin archivo pendiente`() = runTest {
        val repository = FakeExportRepository()
        repository.result = Result.failure(ApiFailure.BadRequest("Reporte inválido"))
        val vm = CsvExportViewModel(repository)

        vm.export(CsvReport.ACCOUNTING, 2026)

        val state = vm.uiState.value
        assertNull(state.exporting)
        assertNull(state.lastExported)
        val error = state.error
        assertTrue(error is ApiFailure.BadRequest)
        assertEquals("Reporte inválido", (error as ApiFailure.BadRequest).detail)
    }

    @Test
    fun `onShared exitoso limpia el archivo pendiente y fallido expone error`() = runTest {
        val repository = FakeExportRepository()
        val vm = CsvExportViewModel(repository)

        vm.export(CsvReport.ACCOUNTING, 2026)
        assertNotNull(vm.uiState.value.lastExported)

        vm.onShared(true)
        assertNull(vm.uiState.value.lastExported)
        assertNull(vm.uiState.value.error)

        vm.export(CsvReport.ACCOUNTING, 2026)
        vm.onShared(false)

        assertNull(vm.uiState.value.lastExported)
        val error = vm.uiState.value.error
        assertTrue(error is ApiFailure.Server)
        assertTrue((error as ApiFailure.Server).detail.orEmpty().contains("compartir"))
    }

    @Test
    fun `clearError limpia el error de exportacion`() = runTest {
        val repository = FakeExportRepository()
        repository.result = Result.failure(ApiFailure.NotFound("No encontrado"))
        val vm = CsvExportViewModel(repository)
        vm.export(CsvReport.SETTLEMENTS, 2025)
        assertNotNull(vm.uiState.value.error)

        vm.clearError()

        assertNull(vm.uiState.value.error)
    }
}
