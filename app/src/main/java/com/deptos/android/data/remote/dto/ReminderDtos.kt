package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class WhatsappRemindersDto(
    val thresholds: ReminderThresholdsDto = ReminderThresholdsDto(),
    @SerialName("generated_at") val generatedAt: String = "",
    val items: List<WhatsappReminderItemDto> = emptyList(),
)

@Serializable
data class ReminderThresholdsDto(
    @SerialName("unpaid_days") val unpaidDays: Int = 0,
    @SerialName("contract_days") val contractDays: Int = 30,
    @SerialName("document_days") val documentDays: Int = 30,
)

@Serializable
data class WhatsappReminderItemDto(
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    @SerialName("tenant_url") val tenantUrl: String? = null,
    val phone: String? = null,
    @SerialName("phone_valid") val phoneValid: Boolean = false,
    @SerialName("wa_url") val waUrl: String? = null,
    @SerialName("total_debt") val totalDebt: String = "0.00",
    @SerialName("unpaid_rents") val unpaidRents: List<ReminderRentDto> = emptyList(),
    val contract: ReminderContractDto? = null,
    val documents: List<ReminderDocumentDto> = emptyList(),
    val message: String = "",
)

@Serializable
data class ReminderRentDto(
    val term: Long,
    @SerialName("period_start") val periodStart: String = "",
    @SerialName("due_date") val dueDate: String = "",
    @SerialName("days_overdue") val daysOverdue: Int = 0,
    val amount: String = "0.00",
    val status: String = "",
)

@Serializable
data class ReminderContractDto(
    @SerialName("end_date") val endDate: String = "",
    @SerialName("days_remaining") val daysRemaining: Int = 0,
)

@Serializable
data class ReminderDocumentDto(
    @SerialName("document_id") val documentId: Int,
    val name: String = "",
    @SerialName("expiry_date") val expiryDate: String? = null,
    @SerialName("days_until_expiry") val daysUntilExpiry: Int? = null,
    val expired: Boolean = false,
)
