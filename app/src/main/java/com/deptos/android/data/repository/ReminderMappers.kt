package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.ReminderContractDto
import com.deptos.android.data.remote.dto.ReminderDocumentDto
import com.deptos.android.data.remote.dto.ReminderRentDto
import com.deptos.android.data.remote.dto.ReminderThresholdsDto
import com.deptos.android.data.remote.dto.WhatsappReminderItemDto
import com.deptos.android.data.remote.dto.WhatsappRemindersDto
import com.deptos.android.domain.model.ReminderContract
import com.deptos.android.domain.model.ReminderDocument
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.domain.model.WhatsappReminders

fun WhatsappRemindersDto.toDomain(): WhatsappReminders = WhatsappReminders(
    thresholds = thresholds.toDomain(),
    generatedAt = generatedAt,
    items = items.map { it.toDomain() },
)

private fun ReminderThresholdsDto.toDomain(): ReminderThresholds = ReminderThresholds(
    unpaidDays = unpaidDays,
    contractDays = contractDays,
    documentDays = documentDays,
)

private fun WhatsappReminderItemDto.toDomain(): TenantReminder = TenantReminder(
    tenantId = tenantId,
    tenantName = tenantName,
    tenantUrl = tenantUrl,
    phone = phone,
    phoneValid = phoneValid,
    waUrl = waUrl,
    totalDebt = totalDebt,
    unpaidRents = unpaidRents.map { it.toDomain() },
    contract = contract?.toDomain(),
    documents = documents.map { it.toDomain() },
    message = message,
)

private fun ReminderRentDto.toDomain(): UnpaidRentReminder = UnpaidRentReminder(
    term = term,
    periodStart = periodStart,
    dueDate = dueDate,
    daysOverdue = daysOverdue,
    amount = amount,
    status = ReminderRentStatus.fromWire(status),
)

private fun ReminderContractDto.toDomain(): ReminderContract = ReminderContract(
    endDate = endDate,
    daysRemaining = daysRemaining,
)

private fun ReminderDocumentDto.toDomain(): ReminderDocument = ReminderDocument(
    documentId = documentId,
    name = name,
    expiryDate = expiryDate,
    daysUntilExpiry = daysUntilExpiry,
    expired = expired,
)
