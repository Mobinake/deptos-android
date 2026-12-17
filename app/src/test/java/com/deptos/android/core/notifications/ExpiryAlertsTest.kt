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

    @Test
    fun `dia 1 utiliza el texto vence manana`() {
        val tomorrow = today.plusDays(1).toString()
        val alerts = ExpiryAlerts.build(
            today = today,
            tenants = listOf(TenantAlertInput(tenantId = 21, name = "Ana", endDate = tomorrow)),
            documents = listOf(DocumentAlertInput(id = 4, name = "Contrato", expiryDate = tomorrow)),
            conflictCount = 0,
        )

        assertEquals(2, alerts.size)
        val contract = alerts.first { it.kind == AlertKind.CONTRACT }
        assertEquals("contract-21-$tomorrow", contract.key)
        assertEquals("Ana vence mañana ($tomorrow).", contract.body)
        val document = alerts.first { it.kind == AlertKind.DOCUMENT }
        assertEquals("document-4-$tomorrow", document.key)
        assertEquals("Contrato vence mañana ($tomorrow).", document.body)
    }

    @Test
    fun `limites del horizonte incluyen horizonDays y excluyen horizonDays mas 1`() {
        val atLimit = today.plusDays(ExpiryAlerts.DEFAULT_HORIZON_DAYS).toString()
        val overLimit = today.plusDays(ExpiryAlerts.DEFAULT_HORIZON_DAYS + 1).toString()
        val alerts = ExpiryAlerts.build(
            today = today,
            tenants = listOf(
                TenantAlertInput(tenantId = 1, name = "En limite", endDate = atLimit),
                TenantAlertInput(tenantId = 2, name = "Fuera", endDate = overLimit),
            ),
            documents = listOf(
                DocumentAlertInput(id = 1, name = "En limite", expiryDate = atLimit),
                DocumentAlertInput(id = 2, name = "Fuera", expiryDate = overLimit),
            ),
            conflictCount = 0,
        )

        assertEquals(
            listOf("contract-1-$atLimit", "document-1-$atLimit"),
            alerts.map { it.key },
        )
        assertTrue(alerts.all { it.body.contains("vence en 7 días") })
    }

    @Test
    fun `horizonDays personalizado acota contratos y documentos`() {
        val inside = today.plusDays(2).toString()
        val outside = today.plusDays(3).toString()
        val alerts = ExpiryAlerts.build(
            today = today,
            tenants = listOf(
                TenantAlertInput(tenantId = 1, name = "Dentro", endDate = inside),
                TenantAlertInput(tenantId = 2, name = "Fuera", endDate = outside),
            ),
            documents = listOf(
                DocumentAlertInput(id = 10, name = "Dentro", expiryDate = inside),
                DocumentAlertInput(id = 11, name = "Fuera", expiryDate = outside),
            ),
            conflictCount = 0,
            horizonDays = 2,
        )

        assertEquals(
            listOf("contract-1-$inside", "document-10-$inside"),
            alerts.map { it.key },
        )
    }

    @Test
    fun `fecha con espacios se parsea y fecha invalida se ignora`() {
        val spaced = " 2026-12-18 "
        val alerts = ExpiryAlerts.build(
            today = today,
            tenants = listOf(
                TenantAlertInput(tenantId = 21, name = "Con espacios", endDate = spaced),
                TenantAlertInput(tenantId = 22, name = "Formato invalido", endDate = "17-12-2026"),
                TenantAlertInput(tenantId = 23, name = "Blanco", endDate = "   "),
                TenantAlertInput(tenantId = 24, name = "Nulo", endDate = null),
            ),
            documents = listOf(
                DocumentAlertInput(id = 4, name = "Con espacios", expiryDate = spaced),
                DocumentAlertInput(id = 5, name = "Invalida", expiryDate = "2026-13-40"),
                DocumentAlertInput(id = 6, name = "Vacia", expiryDate = ""),
                DocumentAlertInput(id = 7, name = "Nula", expiryDate = null),
            ),
            conflictCount = 0,
        )

        assertEquals(
            listOf("contract-21-2026-12-18", "document-4-2026-12-18"),
            alerts.map { it.key },
        )
        assertTrue(alerts.all { it.body.contains("vence mañana (2026-12-18)") })
    }
}
