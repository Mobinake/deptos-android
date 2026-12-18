package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ExpenseDto(
    val title: String,
    val amount: String,
    @SerialName("begin_date") val beginDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
)

@Serializable
data class TenantContactDto(
    val id: Int = 0,
    val name: String,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

@Serializable
data class TenantContactWriteDto(
    val name: String,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

@Serializable
data class TenantPropertyDto(
    val id: Int = 0,
    @SerialName("property_id") val propertyId: Int,
    val rent: String,
    val expenses: List<ExpenseDto> = emptyList(),
    @SerialName("entry_date") val entryDate: String? = null,
    @SerialName("exit_date") val exitDate: String? = null,
)

@Serializable
data class TenantPropertyWriteDto(
    @SerialName("property_id") val propertyId: Int,
    val rent: String,
    val expenses: List<ExpenseDto> = emptyList(),
    @SerialName("entry_date") val entryDate: String? = null,
    @SerialName("exit_date") val exitDate: String? = null,
)

@Serializable
data class SecurityDepositDto(
    val id: Int,
    val kind: String,
    val amount: String,
    val date: String,
    @SerialName("payment_type") val paymentType: String? = null,
    @SerialName("payment_method") val paymentMethod: String? = null,
    @SerialName("payment_method_label") val paymentMethodLabel: String? = null,
    val reference: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class SecurityDepositCreateDto(
    val kind: String,
    val amount: String,
    val date: String,
    @SerialName("payment_type") val paymentType: String? = null,
    @SerialName("payment_method") val paymentMethod: String? = null,
    val reference: String? = null,
)

@Serializable
data class TenantDto(
    val id: Int,
    val reference: String? = null,
    @SerialName("lease_id") val leaseId: Int,
    val name: String,
    @SerialName("is_company") val isCompany: Boolean = false,
    val company: String? = null,
    val manager: String? = null,
    @SerialName("legal_form") val legalForm: String? = null,
    @SerialName("tax_id") val taxId: String? = null,
    val capital: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @SerialName("zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    @SerialName("begin_date") val beginDate: String,
    @SerialName("end_date") val endDate: String,
    @SerialName("termination_date") val terminationDate: String? = null,
    @SerialName("is_vat") val isVat: Boolean = false,
    @SerialName("vat_ratio") val vatRatio: String = "0",
    val discount: String = "0",
    @SerialName("expected_security_deposit") val expectedSecurityDeposit: String? = null,
    @SerialName("renewal_count") val renewalCount: Int = 0,
    @SerialName("last_renewed_at") val lastRenewedAt: String? = null,
    val status: String = "active",
    val contacts: List<TenantContactDto> = emptyList(),
    val properties: List<TenantPropertyDto> = emptyList(),
    val deposits: List<SecurityDepositDto> = emptyList(),
    @SerialName("deposit_balance") val depositBalance: String = "0",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("duplicate_warning") val duplicateWarning: DuplicateWarningDto? = null,
)

@Serializable
data class TenantWriteDto(
    val reference: String? = null,
    @SerialName("lease_id") val leaseId: Int,
    val name: String,
    @SerialName("is_company") val isCompany: Boolean = false,
    val company: String? = null,
    val manager: String? = null,
    @SerialName("legal_form") val legalForm: String? = null,
    @SerialName("tax_id") val taxId: String? = null,
    val capital: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @SerialName("zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    @SerialName("begin_date") val beginDate: String,
    @SerialName("end_date") val endDate: String,
    @SerialName("is_vat") val isVat: Boolean = false,
    @SerialName("vat_ratio") val vatRatio: String = "0",
    val discount: String = "0",
    @SerialName("expected_security_deposit") val expectedSecurityDeposit: String? = null,
    val contacts: List<TenantContactWriteDto> = emptyList(),
    val properties: List<TenantPropertyWriteDto> = emptyList(),
)

@Serializable
data class TenantTerminateRequest(
    @SerialName("termination_date") val terminationDate: String,
    @SerialName("refund_deposit_amount") val refundDepositAmount: String? = null,
    @SerialName("refund_payment_type") val refundPaymentType: String? = null,
    @SerialName("refund_reference") val refundReference: String? = null,
    val notes: String? = null,
)

@Serializable
data class TerminationSettlementDto(
    @SerialName("termination_date") val terminationDate: String,
    @SerialName("final_rent_balance") val finalRentBalance: String,
    @SerialName("deposit_received") val depositReceived: String,
    @SerialName("deposit_refunded") val depositRefunded: String,
    @SerialName("deposit_net") val depositNet: String,
    @SerialName("net_settlement") val netSettlement: String,
    @SerialName("closed_future_rents_count") val closedFutureRentsCount: Int = 0,
    @SerialName("recalculated_rents_count") val recalculatedRentsCount: Int = 0,
    val notes: String? = null,
)

@Serializable
data class ReleasedPropertyDto(
    @SerialName("property_id") val propertyId: Int,
    @SerialName("property_name") val propertyName: String,
    @SerialName("entry_date") val entryDate: String? = null,
    @SerialName("exit_date") val exitDate: String,
    val status: String = "vacant",
)

@Serializable
data class TenantTerminationResponseDto(
    val tenant: TenantDto,
    val settlement: TerminationSettlementDto,
    @SerialName("released_properties") val releasedProperties: List<ReleasedPropertyDto> = emptyList(),
)
