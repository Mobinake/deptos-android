package com.deptos.android.data.repository

import com.deptos.android.data.local.RentEntity
import com.deptos.android.data.local.RentLineItemEntity
import com.deptos.android.data.local.RentPaymentEntity
import com.deptos.android.data.local.RentWithDetails
import com.deptos.android.data.remote.dto.RentAdjustmentItemDto
import com.deptos.android.data.remote.dto.RentAdjustmentsRequest
import com.deptos.android.data.remote.dto.RentDetailDto
import com.deptos.android.data.remote.dto.RentLineItemDto
import com.deptos.android.data.remote.dto.RentMonthTotalsDto
import com.deptos.android.data.remote.dto.RentPaymentDto
import com.deptos.android.data.remote.dto.RentPaymentInDto
import com.deptos.android.data.remote.dto.RentSummaryDto
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentAdjustmentDraft
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineKind
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.model.RentTotal
import java.math.RoundingMode

internal fun RentEntity.toDomain(): RentSummary = RentSummary(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = year,
    month = month,
    periodStart = periodStart,
    periodEnd = periodEnd,
    dueDate = dueDate,
    preTaxAmount = MoneyFormat.parse(preTaxAmount),
    charges = MoneyFormat.parse(charges),
    debts = MoneyFormat.parse(debts),
    discount = MoneyFormat.parse(discount),
    vat = MoneyFormat.parse(vat),
    balance = MoneyFormat.parse(balance),
    grandTotal = MoneyFormat.parse(grandTotal),
    payment = MoneyFormat.parse(payment),
    remaining = MoneyFormat.parse(remaining),
    status = RentStatus.fromWire(status),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentLineItemEntity.toDomain(): RentLineItem = RentLineItem(
    id = id,
    kind = RentLineKind.fromWire(kind),
    source = RentLineSource.fromWire(source),
    description = description,
    amount = MoneyFormat.parse(amount),
    propertyId = propertyId,
    createdAt = createdAt,
)

internal fun RentPaymentEntity.toDomain(): RentPayment = RentPayment(
    id = id,
    date = date,
    amount = MoneyFormat.parse(amount),
    paymentType = PaymentType.fromWire(paymentType),
    reference = reference,
    paymentMethodCode = paymentMethod,
    paymentMethodLabel = paymentMethodLabel,
    receiptSeriesId = receiptSeriesId,
    receiptNumber = receiptNumber,
    receiptPrefix = receiptPrefix,
    receiptLabel = receiptLabel,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentWithDetails.toDomain(): RentDetail {
    val grouped = lineItems.sortedBy { it.id }.groupBy { RentLineKind.fromWire(it.kind) }
    return RentDetail(
        id = rent.id,
        tenantId = rent.tenantId,
        tenantName = rent.tenantName,
        term = rent.term,
        year = rent.year,
        month = rent.month,
        periodStart = rent.periodStart,
        periodEnd = rent.periodEnd,
        dueDate = rent.dueDate,
        status = RentStatus.fromWire(rent.status),
        preTaxAmounts = grouped[RentLineKind.PRE_TAX].orEmpty().map { it.toDomain() },
        charges = grouped[RentLineKind.CHARGE].orEmpty().map { it.toDomain() },
        debts = grouped[RentLineKind.DEBT].orEmpty().map { it.toDomain() },
        discounts = grouped[RentLineKind.DISCOUNT].orEmpty().map { it.toDomain() },
        vats = grouped[RentLineKind.VAT].orEmpty().map { it.toDomain() },
        payments = payments.sortedWith(compareBy<RentPaymentEntity> { it.date }.thenBy { it.id })
            .map { it.toDomain() },
        total = RentTotal(
            preTaxAmount = MoneyFormat.parse(rent.preTaxAmount),
            charges = MoneyFormat.parse(rent.charges),
            debts = MoneyFormat.parse(rent.debts),
            discount = MoneyFormat.parse(rent.discount),
            vat = MoneyFormat.parse(rent.vat),
            balance = MoneyFormat.parse(rent.balance),
            grandTotal = MoneyFormat.parse(rent.grandTotal),
            payment = MoneyFormat.parse(rent.payment),
            remaining = MoneyFormat.parse(rent.remaining),
        ),
        detailLoaded = rent.detailLoaded,
        createdAt = rent.createdAt,
        updatedAt = rent.updatedAt,
    )
}

internal fun RentSummaryDto.toDomain(): RentSummary = RentSummary(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = MoneyFormat.termYear(term),
    month = MoneyFormat.termMonth(term),
    periodStart = periodStart,
    periodEnd = periodEnd,
    dueDate = dueDate,
    preTaxAmount = MoneyFormat.parse(preTaxAmount),
    charges = MoneyFormat.parse(charges),
    debts = MoneyFormat.parse(debts),
    discount = MoneyFormat.parse(discount),
    vat = MoneyFormat.parse(vat),
    balance = MoneyFormat.parse(balance),
    grandTotal = MoneyFormat.parse(grandTotal),
    payment = MoneyFormat.parse(payment),
    remaining = MoneyFormat.parse(remaining),
    status = RentStatus.fromWire(status),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentSummaryDto.toEntity(existing: RentEntity? = null): RentEntity {
    val preserveDetail = existing != null && existing.detailLoaded && existing.updatedAt == updatedAt
    return RentEntity(
        id = id,
        tenantId = tenantId,
        tenantName = tenantName,
        term = term,
        year = MoneyFormat.termYear(term),
        month = MoneyFormat.termMonth(term),
        periodStart = periodStart,
        periodEnd = periodEnd,
        dueDate = dueDate,
        preTaxAmount = preTaxAmount,
        charges = charges,
        debts = debts,
        discount = discount,
        vat = vat,
        balance = balance,
        grandTotal = grandTotal,
        payment = payment,
        remaining = remaining,
        status = status,
        detailLoaded = preserveDetail,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

internal fun RentMonthTotalsDto.toDomain(): RentMonthTotals = RentMonthTotals(
    count = count,
    paidCount = paidCount,
    partiallyPaidCount = partiallyPaidCount,
    unpaidCount = unpaidCount,
    notDueCount = notDueCount,
    preTaxAmount = MoneyFormat.parse(preTaxAmount),
    charges = MoneyFormat.parse(charges),
    debts = MoneyFormat.parse(debts),
    discount = MoneyFormat.parse(discount),
    vat = MoneyFormat.parse(vat),
    balance = MoneyFormat.parse(balance),
    grandTotal = MoneyFormat.parse(grandTotal),
    payment = MoneyFormat.parse(payment),
    remaining = MoneyFormat.parse(remaining),
)

internal fun RentLineItemDto.toDomain(): RentLineItem = RentLineItem(
    id = id,
    kind = RentLineKind.fromWire(kind),
    source = RentLineSource.fromWire(source),
    description = description,
    amount = MoneyFormat.parse(amount),
    propertyId = propertyId,
    createdAt = createdAt,
)

internal fun RentPaymentDto.toDomain(): RentPayment = RentPayment(
    id = id,
    date = date,
    amount = MoneyFormat.parse(amount),
    paymentType = PaymentType.fromWire(paymentType),
    reference = reference,
    paymentMethodCode = paymentMethod,
    paymentMethodLabel = paymentMethodLabel,
    receiptSeriesId = receiptSeriesId,
    receiptNumber = receiptNumber,
    receiptPrefix = receiptPrefix,
    receiptLabel = receiptLabel,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentDetailDto.toDomain(): RentDetail = RentDetail(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = MoneyFormat.termYear(term),
    month = MoneyFormat.termMonth(term),
    periodStart = periodStart,
    periodEnd = periodEnd,
    dueDate = dueDate,
    status = RentStatus.fromWire(status),
    preTaxAmounts = preTaxAmounts.map { it.toDomain() },
    charges = charges.map { it.toDomain() },
    debts = debts.map { it.toDomain() },
    discounts = discounts.map { it.toDomain() },
    vats = vats.map { it.toDomain() },
    payments = payments.map { it.toDomain() },
    total = RentTotal(
        preTaxAmount = MoneyFormat.parse(total.preTaxAmount),
        charges = MoneyFormat.parse(total.charges),
        debts = MoneyFormat.parse(total.debts),
        discount = MoneyFormat.parse(total.discount),
        vat = MoneyFormat.parse(total.vat),
        balance = MoneyFormat.parse(total.balance),
        grandTotal = MoneyFormat.parse(total.grandTotal),
        payment = MoneyFormat.parse(total.payment),
        remaining = MoneyFormat.parse(total.remaining),
    ),
    detailLoaded = true,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentDetailDto.toEntity(): RentEntity = RentEntity(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = MoneyFormat.termYear(term),
    month = MoneyFormat.termMonth(term),
    periodStart = periodStart,
    periodEnd = periodEnd,
    dueDate = dueDate,
    preTaxAmount = total.preTaxAmount,
    charges = total.charges,
    debts = total.debts,
    discount = total.discount,
    vat = total.vat,
    balance = total.balance,
    grandTotal = total.grandTotal,
    payment = total.payment,
    remaining = total.remaining,
    status = status,
    detailLoaded = true,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RentDetailDto.toLineItemEntities(): List<RentLineItemEntity> =
    (preTaxAmounts + charges + debts + discounts + vats).map { item ->
        RentLineItemEntity(
            id = item.id,
            rentId = id,
            kind = item.kind,
            source = item.source,
            description = item.description,
            amount = item.amount,
            propertyId = item.propertyId,
            createdAt = item.createdAt,
        )
    }

internal fun RentDetailDto.toPaymentEntities(): List<RentPaymentEntity> =
    payments.map { payment ->
        RentPaymentEntity(
            id = payment.id,
            rentId = id,
            date = payment.date,
            amount = payment.amount,
            paymentType = payment.paymentType ?: PaymentType.OTHER.wire,
            reference = payment.reference,
            paymentMethod = payment.paymentMethod,
            paymentMethodLabel = payment.paymentMethodLabel,
            receiptSeriesId = payment.receiptSeriesId,
            receiptNumber = payment.receiptNumber,
            receiptPrefix = payment.receiptPrefix,
            receiptLabel = payment.receiptLabel,
            createdAt = payment.createdAt,
            updatedAt = payment.updatedAt,
        )
    }

internal fun RentPaymentDraft.toPaymentInDto(): RentPaymentInDto {
    val decimal = MoneyFormat.parse(amount)
    val customMethod = paymentMethod?.trim()?.takeIf { it.isNotEmpty() }
    return RentPaymentInDto(
        date = date.trim(),
        amount = decimal.setScale(2, RoundingMode.HALF_UP).toPlainString(),
        paymentType = if (customMethod == null) paymentType.wire else null,
        paymentMethod = customMethod,
        reference = reference?.trim()?.takeIf { it.isNotEmpty() },
    )
}

internal fun RentAdjustmentDraft.toDto(): RentAdjustmentItemDto {
    val decimal = MoneyFormat.parse(amount)
    return RentAdjustmentItemDto(
        description = description.trim(),
        amount = decimal.setScale(2, RoundingMode.HALF_UP).toPlainString(),
        propertyId = propertyId,
    )
}

internal fun RentAdjustmentsDraft.toRequest(): RentAdjustmentsRequest = RentAdjustmentsRequest(
    debts = debts?.map { it.toDto() },
    discounts = discounts?.map { it.toDto() },
)
