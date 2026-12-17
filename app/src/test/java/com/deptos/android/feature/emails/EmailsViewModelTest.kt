package com.deptos.android.feature.emails

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.testing.FakeEmailRepository
import kotlinx.coroutines.CompletableDeferred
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
class EmailsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun emailLog(id: Int, tenantId: Int? = 21, subject: String = "Aviso $id") = EmailLog(
        id = id,
        realmId = 10,
        tenantId = tenantId,
        toEmail = "inquilino$id@example.com",
        subject = subject,
        status = EmailStatus.SENT,
    )

    @Test
    fun `loading pasa a false tras la primera emision`() = runTest(dispatcher) {
        val repository = FakeEmailRepository(listOf(emailLog(1)))
        val vm = EmailsViewModel(repository)

        assertTrue(vm.uiState.value.loading)
        assertTrue(vm.uiState.value.emails.isEmpty())

        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.loading)
        assertEquals(listOf(1), state.emails.map { it.id })
        assertNull(state.error)
    }

    @Test
    fun `setTenant dispara refresh y no recarga con los mismos valores`() = runTest(dispatcher) {
        val repository = FakeEmailRepository(
            listOf(
                emailLog(1, tenantId = 21),
                emailLog(2, tenantId = 22),
            ),
        )
        val vm = EmailsViewModel(repository)
        advanceUntilIdle()

        assertEquals(listOf<Int?>(null), repository.observedTenants)
        assertEquals(listOf<Int?>(null), repository.refreshTenants)
        assertEquals(1, repository.refreshCalls)
        assertEquals(2, vm.uiState.value.emails.size)

        vm.setTenant(21, "Ana")
        advanceUntilIdle()

        assertEquals(21, vm.uiState.value.tenantId)
        assertEquals("Ana", vm.uiState.value.tenantName)
        assertEquals(listOf<Int?>(null, 21), repository.observedTenants)
        assertEquals(listOf<Int?>(null, 21), repository.refreshTenants)
        assertEquals(2, repository.refreshCalls)
        assertEquals(listOf(1), vm.uiState.value.emails.map { it.id })

        vm.setTenant(21, "Ana")
        advanceUntilIdle()

        assertEquals(listOf<Int?>(null, 21), repository.observedTenants)
        assertEquals(listOf<Int?>(null, 21), repository.refreshTenants)
        assertEquals(2, repository.refreshCalls)
        assertEquals(listOf(1), vm.uiState.value.emails.map { it.id })
    }

    @Test
    fun `guard de concurrencia evita un segundo refresh mientras refresca`() = runTest(dispatcher) {
        val repository = FakeEmailRepository()
        val gate = CompletableDeferred<Unit>()
        repository.refreshGate = gate
        val vm = EmailsViewModel(repository)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.refreshing)
        assertEquals(1, repository.refreshCalls)

        vm.refresh()
        advanceUntilIdle()

        assertEquals(1, repository.refreshCalls)
        assertTrue(vm.uiState.value.refreshing)

        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.refreshing)
        assertNull(vm.uiState.value.error)
        assertEquals(1, repository.refreshCalls)
    }

    @Test
    fun `error de refresh conserva los correos cacheados`() = runTest(dispatcher) {
        val cached = listOf(emailLog(1, tenantId = 21), emailLog(2, tenantId = 21))
        val repository = FakeEmailRepository(cached)
        repository.refreshResult = Result.failure(ApiFailure.Server(503, "Sin red"))
        val vm = EmailsViewModel(repository)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(1, 2), state.emails.map { it.id })
        assertEquals("Sin red", (state.error as ApiFailure.Server).detail)
        assertFalse(state.refreshing)
        assertFalse(state.loading)

        vm.setTenant(21, "Ana")
        advanceUntilIdle()

        assertEquals(listOf(1, 2), vm.uiState.value.emails.map { it.id })
        assertEquals("Sin red", (vm.uiState.value.error as ApiFailure.Server).detail)
        assertEquals(2, repository.refreshCalls)
    }

    @Test
    fun `clearError limpia el error de refresh`() = runTest(dispatcher) {
        val repository = FakeEmailRepository()
        repository.refreshResult = Result.failure(ApiFailure.Server(500, "Error"))
        val vm = EmailsViewModel(repository)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.error is ApiFailure.Server)

        vm.clearError()

        assertNull(vm.uiState.value.error)
    }
}
