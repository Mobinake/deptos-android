package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RentLineItemDto(
    val id: Int,
    val kind: String,
    val source: String,
    val description: String,
    val amount: String,
    @SerialName("property_id") val propertyId: Int? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class RentPaymentInDto(
    val date: String,
    val amount: String,
    @SerialName("payment_type") val paymentType: String? = null,
    @SerialName("payment_method") val paymentMethod: String? = null,
    val reference: String? = null,
)

@Serializable
data class RentPaymentsCreateDto(
    val payments: List<RentPaymentInDto>,
)

@Serializable
data class RentPaymentDto(
    val id: Int,
    val date: String,
    val amount: String,
    @SerialName("payment_type") val paymentType: String? = null,
    @SerialName("payment_method") val paymentMethod: String? = null,
    @SerialName("payment_method_label") val paymentMethodLabel: String? = null,
    @SerialName("receipt_series_id") val receiptSeriesId: Int? = null,
    @SerialName("receipt_number") val receiptNumber: Int? = null,
    @SerialName("receipt_prefix") val receiptPrefix: String? = null,
    @SerialName("receipt_label") val receiptLabel: String? = null,
    val reference: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class RentSummaryDto(
    val id: Int,
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    val term: Long,
    @SerialName("period_start") val periodStart: String,
    @SerialName("period_end") val periodEnd: String,
    @SerialName("due_date") val dueDate: String,
    @SerialName("pre_tax_amount") val preTaxAmount: String,
    val charges: String,
    val debts: String,
    val discount: String,
    val vat: String,
    val balance: String,
    @SerialName("grand_total") val grandTotal: String,
    val payment: String,
    val remaining: String,
    val status: String,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class RentMonthTotalsDto(
    val count: Int,
    @SerialName("paid_count") val paidCount: Int,
    @SerialName("partially_paid_count") val partiallyPaidCount: Int,
    @SerialName("unpaid_count") val unpaidCount: Int,
    @SerialName("not_due_count") val notDueCount: Int,
    @SerialName("pre_tax_amount") val preTaxAmount: String,
    val charges: String,
    val debts: String,
    val discount: String,
    val vat: String,
    val balance: String,
    @SerialName("grand_total") val grandTotal: String,
    val payment: String,
    val remaining: String,
)

@Serializable
data class MonthlyRentsDto(
    val year: Int,
    val month: Int,
    val items: List<RentSummaryDto> = emptyList(),
    val totals: RentMonthTotalsDto,
)

@Serializable
data class TenantRentsDto(
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    val items: List<RentSummaryDto> = emptyList(),
)

@Serializable
data class RentTotalDto(
    @SerialName("pre_tax_amount") val preTaxAmount: String,
    val charges: String,
    val debts: String,
    val discount: String,
    val vat: String,
    val balance: String,
    @SerialName("grand_total") val grandTotal: String,
    val payment: String,
    val remaining: String,
)

@Serializable
data class RentDetailDto(
    val id: Int,
    @SerialName("tenant_id") val tenantId: Int,
    @SerialName("tenant_name") val tenantName: String,
    val term: Long,
    @SerialName("period_start") val periodStart: String,
    @SerialName("period_end") val periodEnd: String,
    @SerialName("due_date") val dueDate: String,
    val status: String,
    @SerialName("pre_tax_amounts") val preTaxAmounts: List<RentLineItemDto> = emptyList(),
    val charges: List<RentLineItemDto> = emptyList(),
    val debts: List<RentLineItemDto> = emptyList(),
    val discounts: List<RentLineItemDto> = emptyList(),
    val vats: List<RentLineItemDto> = emptyList(),
    val payments: List<RentPaymentDto> = emptyList(),
    val total: RentTotalDto,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class RentAdjustmentItemDto(
    val description: String,
    val amount: String,
    @SerialName("property_id") val propertyId: Int? = null,
)

@Serializable
data class RentAdjustmentsRequest(
    val debts: List<RentAdjustmentItemDto>? = null,
    val discounts: List<RentAdjustmentItemDto>? = null,
)
