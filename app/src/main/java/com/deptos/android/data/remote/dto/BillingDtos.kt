package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PaymentMethodDto(
    val id: Int,
    val code: String = "",
    val name: String,
    @SerialName("is_standard") val isStandard: Boolean = false,
    val active: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class PaymentMethodCreateDto(
    val name: String,
    val code: String? = null,
    val active: Boolean = true,
)

@Serializable
data class PaymentMethodUpdateDto(
    val name: String? = null,
    val active: Boolean? = null,
)

@Serializable
data class ReceiptSeriesDto(
    val id: Int,
    val name: String? = null,
    val prefix: String,
    @SerialName("initial_number") val initialNumber: Int,
    @SerialName("current_number") val currentNumber: Int? = null,
    @SerialName("next_number") val nextNumber: Int,
    val timbrado: String? = null,
    @SerialName("valid_from") val validFrom: String? = null,
    @SerialName("valid_until") val validUntil: String? = null,
    val active: Boolean = true,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ReceiptSeriesCreateDto(
    val name: String? = null,
    val prefix: String,
    @SerialName("initial_number") val initialNumber: Int = 1,
    val timbrado: String? = null,
    @SerialName("valid_from") val validFrom: String? = null,
    @SerialName("valid_until") val validUntil: String? = null,
    val active: Boolean = false,
)

@Serializable
data class ReceiptSeriesUpdateDto(
    val name: String? = null,
    val prefix: String? = null,
    @SerialName("initial_number") val initialNumber: Int? = null,
    val timbrado: String? = null,
    @SerialName("valid_from") val validFrom: String? = null,
    @SerialName("valid_until") val validUntil: String? = null,
    val active: Boolean? = null,
)
