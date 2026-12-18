package com.deptos.android.domain.model

import java.math.BigDecimal

data class ReminderThresholds(
    val unpaidDays: Int = 0,
    val contractDays: Int = 30,
    val documentDays: Int = 30,
)

enum class ReminderRentStatus(val wire: String) {
    UNPAID("unpaid"),
    PARTIALLY_PAID("partially_paid"),
    ;

    companion object {
        fun fromWire(value: String?): ReminderRentStatus =
            entries.firstOrNull { it.wire == value } ?: UNPAID
    }
}

data class UnpaidRentReminder(
    val term: Long,
    val periodStart: String,
    val dueDate: String,
    val daysOverdue: Int,
    val amount: String,
    val status: ReminderRentStatus,
)

data class ReminderContract(
    val endDate: String,
    val daysRemaining: Int,
)

data class ReminderDocument(
    val documentId: Int,
    val name: String,
    val expiryDate: String?,
    val daysUntilExpiry: Int?,
    val expired: Boolean,
)

data class TenantReminder(
    val tenantId: Int,
    val tenantName: String,
    val tenantUrl: String?,
    val phone: String?,
    val phoneValid: Boolean,
    val waUrl: String?,
    val totalDebt: String,
    val unpaidRents: List<UnpaidRentReminder>,
    val contract: ReminderContract?,
    val documents: List<ReminderDocument>,
    val message: String,
) {
    val canOpenWhatsapp: Boolean get() = phoneValid && !waUrl.isNullOrBlank()

    val whatsappUrl: String? get() = waUrl?.takeIf { canOpenWhatsapp }

    val needsContactUpdate: Boolean get() = !canOpenWhatsapp
}

data class WhatsappReminders(
    val thresholds: ReminderThresholds,
    val generatedAt: String,
    val items: List<TenantReminder>,
)

fun consolidateReminders(items: List<TenantReminder>): List<TenantReminder> {
    val grouped = LinkedHashMap<Int, TenantReminder>()
    items.forEach { item ->
        val existing = grouped[item.tenantId]
        grouped[item.tenantId] = if (existing == null) item else existing.merge(item)
    }
    return grouped.values.toList()
}

private fun TenantReminder.merge(other: TenantReminder): TenantReminder {
    val mergedRents = (unpaidRents + other.unpaidRents).distinctBy { it.term }
    val mergedDocuments = (documents + other.documents).distinctBy { it.documentId }
    return TenantReminder(
        tenantId = tenantId,
        tenantName = tenantName.ifBlank { other.tenantName },
        tenantUrl = tenantUrl ?: other.tenantUrl,
        phone = phone ?: other.phone,
        phoneValid = phoneValid || other.phoneValid,
        waUrl = whatsappUrl ?: other.whatsappUrl ?: waUrl ?: other.waUrl,
        totalDebt = mergedTotalDebt(mergedRents, this, other),
        unpaidRents = mergedRents,
        contract = contract ?: other.contract,
        documents = mergedDocuments,
        message = listOf(message, other.message)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(separator = "\n\n"),
    )
}

private fun mergedTotalDebt(
    mergedRents: List<UnpaidRentReminder>,
    first: TenantReminder,
    second: TenantReminder,
): String {
    val rentsTotal = mergedRents.fold(BigDecimal.ZERO) { acc, rent ->
        acc.add(rent.amount.toBigDecimalOrNull() ?: BigDecimal.ZERO)
    }
    val debtWithoutRents = listOf(first, second)
        .filter { it.unpaidRents.isEmpty() }
        .fold(BigDecimal.ZERO) { acc, reminder ->
            acc.add(reminder.totalDebt.toBigDecimalOrNull() ?: BigDecimal.ZERO)
        }
    return rentsTotal.add(debtWithoutRents).toPlainString()
}
