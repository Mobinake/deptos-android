package com.deptos.android.core.notifications

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryAlertsTest {
    private val today = LocalDate.of(2026, 12, 17)

    @Test
    fun `genera alertas de contratos y documentos dentro del horizonte`() {
        val alerts = ExpiryAlerts.build(
            today = today,
            tenants = listOf(
                TenantAlertInput(tenantId = 21, name = "Ana", endDate = "2026-12-20"),
                TenantAlertInput(tenantId = 22, name = "Lejano", endDate = "2027-01-15"),
                TenantAlertInput(tenantId = 23, name = "Vencido", endDate = "2026-12-10"),
                TenantAlertInput(
                    tenantId = 24,
                    name = "Terminado",
                    endDate = "2026-12-18",
                    status = "terminated",
                ),
                TenantAlertInput(
                    tenantId = 25,
                    name = "Con fecha terminacion",
                    endDate = "2026-12-18",
                    terminationDate = "2026-12-01",
                ),
                TenantAlertInput(tenantId = 26, name = "Fecha invalida", endDate = "sin-fecha"),
            ),
            documents = listOf(
                DocumentAlertInput(id = 4, name = "Contrato firmado", expiryDate = "2026-12-17"),
                DocumentAlertInput(id = 5, name = "Hoy", expiryDate = "2026-12-18"),
                DocumentAlertInput(id = 6, name = "Fuera", expiryDate = "2026-12-30"),
                DocumentAlertInput(id = 7, name = "Sin vencimiento", expiryDate = null),
            ),
            conflictCount = 0,
        )

        assertEquals(3, alerts.size)
        val contract = alerts.first { it.kind == AlertKind.CONTRACT }
        assertEquals("contract-21-2026-12-20", contract.key)
        assertTrue(contract.body.contains("Ana"))
        assertTrue(contract.body.contains("3 días"))
        assertEquals("document-4-2026-12-17", alerts.first { it.key.startsWith("document-4") }.key)
        assertEquals(
            "document-5-2026-12-18",
            alerts.first { it.kind == AlertKind.DOCUMENT && it.body.contains("Hoy") }.key,
        )
        assertTrue(alerts.first { it.key == "document-4-2026-12-17" }.body.contains("vence hoy"))
    }

    @Test
    fun `genera alerta de conflicto de sincronizacion segun la cantidad`() {
        val one = ExpiryAlerts.build(today, emptyList(), emptyList(), conflictCount = 1)
        val many = ExpiryAlerts.build(today, emptyList(), emptyList(), conflictCount = 3)
        val none = ExpiryAlerts.build(today, emptyList(), emptyList(), conflictCount = 0)

        assertEquals(1, one.size)
        assertEquals(AlertKind.SYNC_CONFLICT, one.single().kind)
        assertEquals("sync-conflict-2026-12-17", one.single().key)
        assertTrue(one.single().body.contains("1 cambio pendiente"))
        assertTrue(many.single().body.contains("3 cambios pendientes"))
        assertTrue(none.isEmpty())
    }
}
