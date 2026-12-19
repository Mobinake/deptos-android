package com.deptos.android.domain.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

enum class RentStatus(val wire: String) {
    PAID("paid"),
    PARTIALLY_PAID("partially_paid"),
    UNPAID("unpaid"),
    NOT_DUE("not_due"),
    ;

    companion object {
        fun fromWire(value: String?): RentStatus =
            entries.firstOrNull { it.wire == value } ?: NOT_DUE
    }
}

enum class RentLineKind(val wire: String) {
    PRE_TAX("pre_tax"),
    CHARGE("charge"),
    DEBT("debt"),
    DISCOUNT("discount"),
    VAT("vat"),
    ;

    companion object {
        fun fromWire(value: String?): RentLineKind =
            entries.firstOrNull { it.wire == value } ?: PRE_TAX
    }
}

enum class RentLineSource(val wire: String) {
    CONTRACT("contract"),
    MANUAL("manual"),
    ;

    companion object {
        fun fromWire(value: String?): RentLineSource =
            entries.firstOrNull { it.wire == value } ?: CONTRACT
    }
}

data class RentSummary(
    val id: Int,
    val tenantId: Int,
    val tenantName: String,
    val term: Long,
    val year: Int,
    val month: Int,
    val periodStart: String,
    val periodEnd: String,
    val dueDate: String,
    val preTaxAmount: BigDecimal,
    val charges: BigDecimal,
    val debts: BigDecimal,
    val discount: BigDecimal,
    val vat: BigDecimal,
    val balance: BigDecimal,
    val grandTotal: BigDecimal,
    val payment: BigDecimal,
    val remaining: BigDecimal,
    val status: RentStatus,
    val propertyNames: List<String> = emptyList(),
    val buildingIds: Set<Int> = emptySet(),
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class RentLineItem(
    val id: Int,
    val kind: RentLineKind,
    val source: RentLineSource,
    val description: String,
    val amount: BigDecimal,
    val propertyId: Int? = null,
    val createdAt: String = "",
)

data class RentPayment(
    val id: Int,
    val date: String,
    val amount: BigDecimal,
    val paymentType: PaymentType,
    val reference: String? = null,
    val paymentMethodCode: String? = null,
    val paymentMethodLabel: String? = null,
    val receiptSeriesId: Int? = null,
    val receiptNumber: Int? = null,
    val receiptPrefix: String? = null,
    val receiptLabel: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class RentTotal(
    val preTaxAmount: BigDecimal,
    val charges: BigDecimal,
    val debts: BigDecimal,
    val discount: BigDecimal,
    val vat: BigDecimal,
    val balance: BigDecimal,
    val grandTotal: BigDecimal,
    val payment: BigDecimal,
    val remaining: BigDecimal,
)

data class RentDetail(
    val id: Int,
    val tenantId: Int,
    val tenantName: String,
    val term: Long,
    val year: Int,
    val month: Int,
    val periodStart: String,
    val periodEnd: String,
    val dueDate: String,
    val status: RentStatus,
    val preTaxAmounts: List<RentLineItem>,
    val charges: List<RentLineItem>,
    val debts: List<RentLineItem>,
    val discounts: List<RentLineItem>,
    val vats: List<RentLineItem>,
    val payments: List<RentPayment>,
    val total: RentTotal,
    val detailLoaded: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class RentMonthTotals(
    val count: Int,
    val paidCount: Int,
    val partiallyPaidCount: Int,
    val unpaidCount: Int,
    val notDueCount: Int,
    val preTaxAmount: BigDecimal,
    val charges: BigDecimal,
    val debts: BigDecimal,
    val discount: BigDecimal,
    val vat: BigDecimal,
    val balance: BigDecimal,
    val grandTotal: BigDecimal,
    val payment: BigDecimal,
    val remaining: BigDecimal,
) {
    companion object {
        fun fromItems(items: List<RentSummary>): RentMonthTotals = RentMonthTotals(
            count = items.size,
            paidCount = items.count { it.status == RentStatus.PAID },
            partiallyPaidCount = items.count { it.status == RentStatus.PARTIALLY_PAID },
            unpaidCount = items.count { it.status == RentStatus.UNPAID },
            notDueCount = items.count { it.status == RentStatus.NOT_DUE },
            preTaxAmount = items.sumMoney { it.preTaxAmount },
            charges = items.sumMoney { it.charges },
            debts = items.sumMoney { it.debts },
            discount = items.sumMoney { it.discount },
            vat = items.sumMoney { it.vat },
            balance = items.sumMoney { it.balance },
            grandTotal = items.sumMoney { it.grandTotal },
            payment = items.sumMoney { it.payment },
            remaining = items.sumMoney { it.remaining },
        )
    }
}

data class RentPaymentDraft(
    val amount: String,
    val date: String,
    val paymentType: PaymentType,
    val reference: String? = null,
    val paymentMethod: String? = null,
)

data class RentAdjustmentDraft(
    val description: String,
    val amount: String,
    val propertyId: Int? = null,
)

data class RentAdjustmentsDraft(
    val debts: List<RentAdjustmentDraft>? = null,
    val discounts: List<RentAdjustmentDraft>? = null,
)

object MoneyFormat {
    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    private val symbols = DecimalFormatSymbols(Locale.forLanguageTag("es-PY")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }

    fun parse(raw: String?): BigDecimal {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return ZERO
        return runCatching { BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP) }
            .getOrDefault(ZERO)
    }

    fun format(amount: BigDecimal, currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL): String {
        val scaled = amount.setScale(2, RoundingMode.HALF_UP)
        val hasFraction = scaled.stripTrailingZeros().scale() > 0
        val pattern = if (hasFraction) "#,##0.00" else "#,##0"
        val formatter = DecimalFormat(pattern, symbols)
        val symbol = currencySymbol.trim().ifEmpty { Organization.DEFAULT_CURRENCY_SYMBOL }
        val sign = if (scaled < BigDecimal.ZERO) "-" else ""
        val formatted = formatter.format(scaled.abs())
        return "$sign$symbol $formatted"
    }

    fun termYear(term: Long): Int = (term / 1_000_000L).toInt()

    fun termMonth(term: Long): Int = ((term % 1_000_000L) / 10_000L).toInt()
}

private inline fun List<RentSummary>.sumMoney(selector: (RentSummary) -> BigDecimal): BigDecimal =
    fold(MoneyFormat.ZERO) { acc, item -> acc.add(selector(item)) }
        .setScale(2, RoundingMode.HALF_UP)
