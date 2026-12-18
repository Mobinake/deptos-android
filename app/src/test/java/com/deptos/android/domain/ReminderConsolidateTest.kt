package com.deptos.android.domain

import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.domain.model.consolidateReminders
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderConsolidateTest {
    private fun rent(term: Long, amount: String = "500000.00") = UnpaidRentReminder(
        term = term,
        periodStart = "2026-10-01",
        dueDate = "2026-10-10",
        daysOverdue = 69,
        amount = amount,
        status = ReminderRentStatus.UNPAID,
    )

    private fun reminder(
        tenantId: Int = 1,
        unpaidRents: List<UnpaidRentReminder>,
        totalDebt: String = "500000.00",
    ) = TenantReminder(
        tenantId = tenantId,
        tenantName = "Ana Pérez",
        tenantUrl = "/api/v1/tenants/$tenantId",
        phone = "+595981123456",
        phoneValid = true,
        waUrl = "https://wa.me/595981123456",
        totalDebt = totalDebt,
        unpaidRents = unpaidRents,
        contract = null,
        documents = emptyList(),
        message = "Hola Ana",
    )

    @Test
    fun `dos registros con el mismo alquiler no duplican la deuda`() {
        val items = listOf(
            reminder(unpaidRents = listOf(rent(term = 2026120100L)), totalDebt = "500000.00"),
            reminder(unpaidRents = listOf(rent(term = 2026120100L)), totalDebt = "500000.00"),
        )

        val merged = consolidateReminders(items).single()

        assertEquals(1, merged.unpaidRents.size)
        assertEquals("500000.00", merged.totalDebt)
    }

    @Test
    fun `alquileres solapados suman solo los periodos unicos`() {
        val items = listOf(
            reminder(
                unpaidRents = listOf(rent(term = 2026100100L, amount = "500000.00")),
                totalDebt = "500000.00",
            ),
            reminder(
                unpaidRents = listOf(
                    rent(term = 2026100100L, amount = "500000.00"),
                    rent(term = 2026110100L, amount = "300000.00"),
                ),
                totalDebt = "800000.00",
            ),
        )

        val merged = consolidateReminders(items).single()

        assertEquals(listOf(2026100100L, 2026110100L), merged.unpaidRents.map { it.term })
        assertEquals("800000.00", merged.totalDebt)
    }

    @Test
    fun `registros de inquilinos distintos no se mezclan`() {
        val items = listOf(
            reminder(tenantId = 1, unpaidRents = listOf(rent(term = 1L)), totalDebt = "500000.00"),
            reminder(tenantId = 2, unpaidRents = listOf(rent(term = 2L)), totalDebt = "300000.00"),
        )

        val consolidated = consolidateReminders(items)

        assertEquals(listOf(1, 2), consolidated.map { it.tenantId })
        assertEquals(listOf("500000.00", "300000.00"), consolidated.map { it.totalDebt })
    }
}
