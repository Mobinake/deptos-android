package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.PaymentMethodDto
import com.deptos.android.data.remote.dto.ReceiptSeriesDto
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.ReceiptSeries

internal fun PaymentMethodDto.toDomain(): PaymentMethod = PaymentMethod(
    id = id,
    code = code,
    name = name,
    isStandard = isStandard,
    active = active,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun ReceiptSeriesDto.toDomain(): ReceiptSeries = ReceiptSeries(
    id = id,
    name = name,
    prefix = prefix,
    initialNumber = initialNumber,
    currentNumber = currentNumber,
    nextNumber = nextNumber,
    timbrado = timbrado,
    validFrom = validFrom,
    validUntil = validUntil,
    active = active,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
