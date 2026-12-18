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

private fun TenantReminder.merge(other: TenantReminder): TenantReminder = TenantReminder(
    tenantId = tenantId,
    tenantName = tenantName.ifBlank { other.tenantName },
    tenantUrl = tenantUrl ?: other.tenantUrl,
    phone = phone ?: other.phone,
    phoneValid = phoneValid || other.phoneValid,
    waUrl = whatsappUrl ?: other.whatsappUrl ?: waUrl ?: other.waUrl,
    totalDebt = sumAmounts(totalDebt, other.totalDebt),
    unpaidRents = (unpaidRents + other.unpaidRents).distinctBy { it.term },
    contract = contract ?: other.contract,
    documents = (documents + other.documents).distinctBy { it.documentId },
    message = listOf(message, other.message)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(separator = "\n\n"),
)

private fun sumAmounts(first: String, second: String): String {
    val left = first.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val right = second.toBigDecimalOrNull() ?: BigDecimal.ZERO
    return left.add(right).toPlainString()
}
