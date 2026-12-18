package com.deptos.android.domain.model

data class PaymentMethod(
    val id: Int,
    val code: String,
    val name: String,
    val isStandard: Boolean = false,
    val active: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class ReceiptSeries(
    val id: Int,
    val name: String? = null,
    val prefix: String,
    val initialNumber: Int,
    val currentNumber: Int? = null,
    val nextNumber: Int,
    val timbrado: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val active: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class ReceiptSeriesDraft(
    val name: String? = null,
    val prefix: String,
    val initialNumber: Int = 1,
    val timbrado: String? = null,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val active: Boolean = false,
)
