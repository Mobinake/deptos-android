package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.ContractNearRenewalDto
import com.deptos.android.data.remote.dto.DashboardActivityDto
import com.deptos.android.data.remote.dto.DashboardSummaryDto
import com.deptos.android.data.remote.dto.TodoListDto
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.testing.activityMonthJson
import com.deptos.android.testing.activityTenantJson
import com.deptos.android.testing.contractNearRenewalJson
import com.deptos.android.testing.dashboardActivityJson
import com.deptos.android.testing.dashboardSummaryJson
import com.deptos.android.testing.testJson
import com.deptos.android.testing.todoJson
import com.deptos.android.testing.todosJson
import com.deptos.android.testing.topDebtorJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardMappersTest {
    @Test
    fun `mapea summary con snake_case montos string y listas anidadas`() {
        val json = dashboardSummaryJson(
            year = 2026,
            month = 12,
            total = 3,
            occupied = 2,
            vacant = 1,
            occupancyRate = "66.67",
            expected = "1500000.00",
            collected = "1000000.00",
            pending = "500000.00",
            nearRenewalJson = contractNearRenewalJson(
                tenantId = 21,
                tenantName = "Ana",
                endDate = "2026-12-31",
                daysRemaining = 2,
                reference = "REF-21",
                propertyIds = listOf(5),
                propertyNames = listOf("Depto Centro"),
            ),
            topDebtorsJson = topDebtorJson(
                tenantId = 21,
                tenantName = "Ana",
                totalDebt = "500000.00",
                monthsOwed = 2,
                propertyNames = listOf("Depto Centro", "Depto Norte"),
            ),
        )

        val dto = testJson.decodeFromString<DashboardSummaryDto>(json)
        val domain = dto.toDomain()

        assertEquals(2026, domain.period.year)
        assertEquals(12, domain.period.month)
        assertEquals(3, domain.properties.total)
        assertEquals(2, domain.properties.occupied)
        assertEquals(1, domain.properties.vacant)
        assertEquals("66.67", domain.properties.occupancyRate)
        assertEquals("1500000.00", domain.month.expected)
        assertEquals("1000000.00", domain.month.collected)
        assertEquals("500000.00", domain.month.pending)

        val near = domain.nearRenewal.single()
        assertEquals(21, near.tenantServerId)
        assertNull(near.tenantLocalId)
        assertEquals("Ana", near.tenantName)
        assertEquals("REF-21", near.reference)
        assertEquals("2026-12-31", near.endDate)
        assertEquals(2, near.daysRemaining)
        assertEquals(listOf("Depto Centro"), near.propertyNames)

        val debtor = domain.topDebtors.single()
        assertEquals(21, debtor.tenantId)
        assertEquals("Ana", debtor.tenantName)
        assertEquals("500000.00", debtor.totalDebt)
        assertEquals(2, debtor.monthsOwed)
        assertEquals(listOf("Depto Centro", "Depto Norte"), debtor.propertyNames)
    }

    @Test
    fun `mapea contract near renewal dto con campos opcionales nulos`() {
        val dto = testJson.decodeFromString<ContractNearRenewalDto>(
            contractNearRenewalJson(
                tenantId = 7,
                tenantName = "Bruno",
                endDate = "2026-11-30",
                daysRemaining = 0,
                reference = null,
            ),
        )

        val domain = dto.toDomain()

        assertEquals(7, domain.tenantServerId)
        assertNull(domain.tenantLocalId)
        assertEquals("Bruno", domain.tenantName)
        assertNull(domain.reference)
        assertEquals("2026-11-30", domain.endDate)
        assertEquals(0, domain.daysRemaining)
        assertTrue(domain.propertyNames.isEmpty())
    }

    @Test
    fun `mapea todos preservando orden completed blocked y optional`() {
        val json = todosJson(
            listOf(
                todoJson("setup_contract", "Crear una plantilla de contrato", completed = true),
                todoJson("setup_property", "Crear una propiedad", completed = true),
                todoJson("setup_tenant", "Crear un inquilino", completed = false, blocked = true),
                todoJson("setup_email", "Configurar el correo SMTP", completed = false, optional = true),
            ).joinToString(","),
        )

        val domain = testJson.decodeFromString<TodoListDto>(json).toDomain()

        assertEquals(4, domain.size)
        assertEquals(
            listOf("setup_contract", "setup_property", "setup_tenant", "setup_email"),
            domain.map { it.key },
        )
        assertTrue(domain[0].completed)
        assertEquals(false, domain[2].completed)
        assertTrue(domain[2].blocked)
        assertEquals(false, domain[2].optional)
        assertTrue(domain[3].optional)
        assertEquals("Configurar el correo SMTP", domain[3].label)
    }

    @Test
    fun `mapea actividad anual con 12 meses en orden`() {
        val months = (1..12).joinToString(",") { month ->
            activityMonthJson(
                month = month,
                total = if (month == 1) "1500000.00" else "0.00",
                paid = if (month == 1) "750000.00" else "0.00",
                balance = if (month == 1) "750000.00" else "0.00",
            )
        }
        val json = dashboardActivityJson(
            year = 2026,
            tenantsJson = activityTenantJson(
                tenantId = 1,
                tenantName = "Ana",
                reference = null,
                monthsJson = months,
            ),
        )

        val domain = testJson.decodeFromString<DashboardActivityDto>(json).toDomain()

        assertEquals(2026, domain.year)
        val tenant = domain.tenants.single()
        assertEquals(1, tenant.tenantId)
        assertEquals("Ana", tenant.tenantName)
        assertNull(tenant.reference)
        assertEquals(12, tenant.months.size)
        assertEquals((1..12).toList(), tenant.months.map { it.month })
        assertEquals("1500000.00", tenant.months.first().total)
        assertEquals("750000.00", tenant.months.first().paid)
        assertEquals("750000.00", tenant.months.first().balance)
        assertEquals("0.00", tenant.months[5].balance)
    }

    @Test
    fun `los reportes csv exponen los slugs exactos del contrato`() {
        assertEquals(
            listOf("tenants-incoming", "tenants-outgoing", "settlements", "accounting"),
            CsvReport.entries.map { it.wire },
        )
        assertEquals(CsvReport.TENANTS_INCOMING, CsvReport.fromWire("tenants-incoming"))
        assertEquals(CsvReport.TENANTS_OUTGOING, CsvReport.fromWire("tenants-outgoing"))
        assertEquals(CsvReport.SETTLEMENTS, CsvReport.fromWire("settlements"))
        assertEquals(CsvReport.ACCOUNTING, CsvReport.fromWire("accounting"))
        assertNull(CsvReport.fromWire("otro"))
        assertNull(CsvReport.fromWire(null))
    }
}
