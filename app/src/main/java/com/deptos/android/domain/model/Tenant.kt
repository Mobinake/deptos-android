package com.deptos.android.domain.model

import java.math.BigDecimal
import kotlinx.serialization.Serializable

enum class TenantStatus(val wire: String) {
    ACTIVE("active"),
    TERMINATED("terminated"),
    ;

    companion object {
        fun fromWire(value: String?): TenantStatus =
            entries.firstOrNull { it.wire == value } ?: ACTIVE
    }
}

enum class PaymentType(val wire: String) {
    TRANSFER("transfer"),
    CARD("card"),
    CASH("cash"),
    CHEQUE("cheque"),
    DIRECT_DEBIT("direct_debit"),
    OTHER("other"),
    ;

    companion object {
        fun fromWire(value: String?): PaymentType =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class SecurityDepositKind(val wire: String) {
    ENTRY("entry"),
    REFUND("refund"),
    ;

    companion object {
        fun fromWire(value: String?): SecurityDepositKind =
            entries.firstOrNull { it.wire == value } ?: ENTRY
    }
}

@Serializable
data class Expense(
    val title: String,
    val amount: String,
    val beginDate: String? = null,
    val endDate: String? = null,
)

data class TenantContact(
    val id: Int? = null,
    val name: String,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

data class TenantProperty(
    val id: Int? = null,
    val propertyId: Int,
    val rent: String,
    val expenses: List<Expense> = emptyList(),
    val entryDate: String? = null,
    val exitDate: String? = null,
)

data class SecurityDeposit(
    val id: Int? = null,
    val kind: SecurityDepositKind,
    val amount: String,
    val date: String,
    val paymentType: PaymentType,
    val reference: String? = null,
    val paymentMethodCode: String? = null,
    val paymentMethodLabel: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class Tenant(
    val localId: String,
    val serverId: Int? = null,
    val reference: String? = null,
    val leaseId: Int,
    val name: String,
    val isCompany: Boolean = false,
    val company: String? = null,
    val manager: String? = null,
    val legalForm: String? = null,
    val taxId: String? = null,
    val capital: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val beginDate: String,
    val endDate: String,
    val terminationDate: String? = null,
    val isVat: Boolean = false,
    val vatRatio: String = "0",
    val discount: String = "0",
    val expectedSecurityDeposit: String? = null,
    val renewalCount: Int = 0,
    val lastRenewedAt: String? = null,
    val status: TenantStatus = TenantStatus.ACTIVE,
    val contacts: List<TenantContact> = emptyList(),
    val properties: List<TenantProperty> = emptyList(),
    val deposits: List<SecurityDeposit> = emptyList(),
    val depositBalance: String = "0",
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
    val createdAt: String = "",
    val updatedAt: String = "",
    val duplicateWarning: DuplicateWarning? = null,
)

data class TenantContactDraft(
    val name: String,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

data class TenantPropertyDraft(
    val propertyId: Int,
    val rent: String,
    val expenses: List<Expense> = emptyList(),
    val entryDate: String? = null,
    val exitDate: String? = null,
)

data class TenantDraft(
    val reference: String? = null,
    val leaseId: Int,
    val name: String,
    val isCompany: Boolean = false,
    val company: String? = null,
    val manager: String? = null,
    val legalForm: String? = null,
    val taxId: String? = null,
    val capital: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val beginDate: String,
    val endDate: String,
    val isVat: Boolean = false,
    val vatRatio: String = "0",
    val discount: String = "0",
    val expectedSecurityDeposit: String? = null,
    val contacts: List<TenantContactDraft> = emptyList(),
    val properties: List<TenantPropertyDraft> = emptyList(),
)

data class SecurityDepositDraft(
    val kind: SecurityDepositKind,
    val amount: String,
    val date: String,
    val paymentType: PaymentType,
    val reference: String? = null,
    val paymentMethod: String? = null,
)

data class TenantTerminationDraft(
    val terminationDate: String,
    val refundDepositAmount: String? = null,
    val refundPaymentType: PaymentType? = null,
    val refundReference: String? = null,
    val notes: String? = null,
)

data class TerminationSettlement(
    val terminationDate: String,
    val finalRentBalance: BigDecimal,
    val depositReceived: BigDecimal,
    val depositRefunded: BigDecimal,
    val depositNet: BigDecimal,
    val netSettlement: BigDecimal,
    val closedFutureRentsCount: Int,
    val recalculatedRentsCount: Int,
    val notes: String? = null,
)

data class ReleasedProperty(
    val propertyId: Int,
    val propertyName: String,
    val entryDate: String? = null,
    val exitDate: String,
    val status: String = Property.STATUS_VACANT,
)

data class TenantTerminationResult(
    val tenant: Tenant,
    val settlement: TerminationSettlement,
    val releasedProperties: List<ReleasedProperty>,
)
