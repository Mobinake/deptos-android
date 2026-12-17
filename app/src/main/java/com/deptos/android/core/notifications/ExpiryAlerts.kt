package com.deptos.android.core.notifications

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

enum class AlertKind(val wire: String) {
    CONTRACT("contract"),
    DOCUMENT("document"),
    SYNC_CONFLICT("sync_conflict"),
}

data class TenantAlertInput(
    val tenantId: Int?,
    val name: String,
    val endDate: String?,
    val status: String = "active",
    val terminationDate: String? = null,
)

data class DocumentAlertInput(
    val id: Int,
    val name: String,
    val expiryDate: String?,
)

data class PendingAlert(
    val key: String,
    val kind: AlertKind,
    val title: String,
    val body: String,
)

object ExpiryAlerts {
    const val DEFAULT_HORIZON_DAYS = 7L

    fun build(
        today: LocalDate,
        tenants: List<TenantAlertInput>,
        documents: List<DocumentAlertInput>,
        conflictCount: Int,
        horizonDays: Long = DEFAULT_HORIZON_DAYS,
    ): List<PendingAlert> = buildList {
        tenants.forEach { tenant ->
            if (!tenant.status.equals("active", ignoreCase = true)) return@forEach
            if (!tenant.terminationDate.isNullOrBlank()) return@forEach
            val end = parseDate(tenant.endDate) ?: return@forEach
            val days = ChronoUnit.DAYS.between(today, end)
            if (days !in 0..horizonDays) return@forEach
            val suffix = when (days) {
                0L -> "vence hoy"
                1L -> "vence mañana"
                else -> "vence en $days días"
            }
            add(
                PendingAlert(
                    key = "contract-${tenant.tenantId ?: tenant.name}-$end",
                    kind = AlertKind.CONTRACT,
                    title = "Contrato próximo a vencer",
                    body = "${tenant.name} $suffix ($end).",
                ),
            )
        }
        documents.forEach { document ->
            val expiry = parseDate(document.expiryDate) ?: return@forEach
            val days = ChronoUnit.DAYS.between(today, expiry)
            if (days !in 0..horizonDays) return@forEach
            val suffix = when (days) {
                0L -> "vence hoy"
                1L -> "vence mañana"
                else -> "vence en $days días"
            }
            add(
                PendingAlert(
                    key = "document-${document.id}-$expiry",
                    kind = AlertKind.DOCUMENT,
                    title = "Documento por vencer",
                    body = "${document.name} $suffix ($expiry).",
                ),
            )
        }
        if (conflictCount > 0) {
            val plural = if (conflictCount == 1) "cambio pendiente" else "cambios pendientes"
            add(
                PendingAlert(
                    key = "sync-conflict-$today",
                    kind = AlertKind.SYNC_CONFLICT,
                    title = "Conflictos de sincronización",
                    body = "Tenés $conflictCount $plural con conflicto. Revisalos en la app.",
                ),
            )
        }
    }

    private fun parseDate(raw: String?): LocalDate? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return try {
            LocalDate.parse(value)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
