package com.deptos.android.feature.reminders

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.share.WhatsAppLink
import com.deptos.android.domain.model.ReminderContract
import com.deptos.android.domain.model.ReminderDocument
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.domain.model.WhatsappReminders
import com.deptos.android.testing.FakeReminderRepository
import java.io.IOException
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
class RemindersViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun rent(
        term: Long = 3L,
        status: ReminderRentStatus = ReminderRentStatus.UNPAID,
        daysOverdue: Int = 69,
    ) = UnpaidRentReminder(
        term = term,
        periodStart = "2026-10-01",
        dueDate = "2026-10-10",
        daysOverdue = daysOverdue,
        amount = "500000.00",
        status = status,
    )

    private fun reminder(
        tenantId: Int = 1,
        tenantName: String = "Ana Pérez",
        phone: String? = "+595981123456",
        phoneValid: Boolean = true,
        waUrl: String? = "https://wa.me/595981123456?text=Hola%20Ana",
        unpaidRents: List<UnpaidRentReminder> = listOf(rent()),
        contract: ReminderContract? = ReminderContract(endDate = "2027-01-15", daysRemaining = 28),
        documents: List<ReminderDocument> = listOf(
            ReminderDocument(
                documentId = 5,
                name = "Contrato firmado",
                expiryDate = "2026-12-01",
                daysUntilExpiry = -17,
                expired = true,
            ),
        ),
        totalDebt: String = "500000.00",
        message: String = "Hola Ana, tenés pendientes.",
    ) = TenantReminder(
        tenantId = tenantId,
        tenantName = tenantName,
        tenantUrl = "/api/v1/tenants/$tenantId",
        phone = phone,
        phoneValid = phoneValid,
        waUrl = waUrl,
        totalDebt = totalDebt,
        unpaidRents = unpaidRents,
        contract = contract,
        documents = documents,
        message = message,
    )

    private fun result(
        items: List<TenantReminder> = listOf(reminder()),
        thresholds: ReminderThresholds = ReminderThresholds(),
    ) = Result.success(
        WhatsappReminders(
            thresholds = thresholds,
            generatedAt = "2026-12-18T14:00:00Z",
            items = items,
        ),
    )

    @Test
    fun `carga inicial con los umbrales por defecto y expone la lista`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result())
        val viewModel = RemindersViewModel(repository)

        assertTrue(viewModel.uiState.value.loading)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertNull(state.error)
        assertEquals(listOf(ReminderThresholds(0, 30, 30)), repository.requests)
        assertEquals("0", state.unpaidDaysInput)
        assertEquals("30", state.contractDaysInput)
        assertEquals("30", state.documentDaysInput)
        assertEquals(ReminderThresholds(0, 30, 30), state.appliedThresholds)
        assertEquals("2026-12-18T14:00:00Z", state.generatedAt)
        assertFalse(state.isEmpty)
        assertTrue(state.hasReminders)
        val item = state.reminders.single()
        assertEquals("Ana Pérez", item.tenantName)
        assertEquals(1, item.unpaidRents.size)
        assertEquals(69, item.unpaidRents.single().daysOverdue)
        assertEquals("2027-01-15", item.contract?.endDate)
        assertEquals("Contrato firmado", item.documents.single().name)
        assertEquals("Hola Ana, tenés pendientes.", item.message)
    }

    @Test
    fun `sin items queda en estado vacio`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result(items = emptyList()))
        val viewModel = RemindersViewModel(repository)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertNull(state.error)
        assertTrue(state.reminders.isEmpty())
        assertTrue(state.isEmpty)
        assertFalse(state.hasReminders)
    }

    @Test
    fun `error de red expone el fallo y permite refrescar`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(Result.failure(ApiFailure.Network(IOException("sin red"))))
        repository.enqueue(result(items = listOf(reminder(tenantName = "Ana Recuperada"))))
        val viewModel = RemindersViewModel(repository)

        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertFalse(failed.loading)
        assertTrue(failed.error is ApiFailure.Network)
        assertFalse(failed.isEmpty)

        viewModel.refresh()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.error)
        assertEquals("Ana Recuperada", recovered.reminders.single().tenantName)
        assertEquals(2, repository.requests.size)
    }

    @Test
    fun `consolida pendientes de un mismo inquilino en una sola tarjeta`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(
            result(
                items = listOf(
                    reminder(
                        tenantId = 1,
                        unpaidRents = listOf(rent(term = 3L)),
                        documents = emptyList(),
                        totalDebt = "500000.00",
                        message = "Parte 1",
                    ),
                    reminder(
                        tenantId = 1,
                        unpaidRents = listOf(rent(term = 4L), rent(term = 3L)),
                        documents = listOf(
                            ReminderDocument(
                                documentId = 5,
                                name = "Contrato firmado",
                                expiryDate = "2026-12-01",
                                daysUntilExpiry = -17,
                                expired = true,
                            ),
                        ),
                        totalDebt = "1000000.00",
                        message = "Parte 2",
                    ),
                    reminder(tenantId = 2, tenantName = "Luis Gómez"),
                ),
            ),
        )
        val viewModel = RemindersViewModel(repository)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(1, 2), state.reminders.map { it.tenantId })
        val merged = state.reminders.first()
        assertEquals(listOf(3L, 4L), merged.unpaidRents.map { it.term })
        assertEquals(1, merged.documents.size)
        assertEquals("1000000.00", merged.totalDebt)
        assertEquals("Parte 1\n\nParte 2", merged.message)
    }

    @Test
    fun `aplicar umbrales envia los nuevos valores y actualiza el estado`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result())
        repository.enqueue(
            result(
                items = listOf(reminder()),
                thresholds = ReminderThresholds(unpaidDays = 10, contractDays = 45, documentDays = 15),
            ),
        )
        val viewModel = RemindersViewModel(repository)
        advanceUntilIdle()

        viewModel.updateUnpaidDays("10")
        viewModel.updateContractDays("45")
        viewModel.updateDocumentDays("15")
        viewModel.applyThresholds()
        advanceUntilIdle()

        assertEquals(
            listOf(
                ReminderThresholds(0, 30, 30),
                ReminderThresholds(10, 45, 15),
            ),
            repository.requests,
        )
        val state = viewModel.uiState.value
        assertEquals(ReminderThresholds(10, 45, 15), state.appliedThresholds)
        assertFalse(state.thresholdsError)
    }

    @Test
    fun `refrescar reutiliza los ultimos umbrales aplicados`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result(thresholds = ReminderThresholds(7, 20, 25)))
        repository.enqueue(result(thresholds = ReminderThresholds(7, 20, 25)))
        val viewModel = RemindersViewModel(repository)
        advanceUntilIdle()

        viewModel.updateContractDays("99")
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(
            listOf(
                ReminderThresholds(0, 30, 30),
                ReminderThresholds(7, 20, 25),
            ),
            repository.requests,
        )
    }

    @Test
    fun `umbral invalido no consulta al servidor y marca el error de entrada`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result())
        val viewModel = RemindersViewModel(repository)
        advanceUntilIdle()

        viewModel.updateUnpaidDays("3651")
        viewModel.applyThresholds()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.thresholdsError)
        assertEquals(1, repository.requests.size)

        viewModel.updateUnpaidDays("")
        viewModel.applyThresholds()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.thresholdsError)
        assertEquals(1, repository.requests.size)
    }

    @Test
    fun `sanea la entrada de dias a solo digitos`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(result())
        val viewModel = RemindersViewModel(repository)
        advanceUntilIdle()

        viewModel.updateUnpaidDays("1a2")

        assertEquals("12", viewModel.uiState.value.unpaidDaysInput)
        assertFalse(viewModel.uiState.value.thresholdsError)
    }

    @Test
    fun `inquilino sin telefono valido no ofrece whatsapp y pide actualizar contacto`() = runTest(dispatcher) {
        val repository = FakeReminderRepository()
        repository.enqueue(
            result(
                items = listOf(
                    reminder(
                        tenantId = 1,
                        phone = null,
                        phoneValid = false,
                        waUrl = null,
                    ),
                    reminder(tenantId = 2, tenantName = "Luis Gómez"),
                ),
            ),
        )
        val viewModel = RemindersViewModel(repository)

        advanceUntilIdle()

        val (withoutPhone, withPhone) = viewModel.uiState.value.reminders
        assertTrue(withoutPhone.needsContactUpdate)
        assertFalse(withoutPhone.canOpenWhatsapp)
        assertNull(withoutPhone.whatsappUrl)
        assertEquals("https://wa.me/595981123456?text=Hola%20Ana", withPhone.whatsappUrl)
        assertFalse(withPhone.needsContactUpdate)
    }

    @Test
    fun `arma enlace wa me con telefono y mensaje consolidados`() {
        val url = WhatsAppLink.buildUrl(
            phone = "0981 123 456",
            message = "Hola Ana, tenés pendientes.",
        )

        assertEquals(
            "https://wa.me/595981123456?text=Hola%20Ana%2C%20ten%C3%A9s%20pendientes.",
            url,
        )
    }
}
