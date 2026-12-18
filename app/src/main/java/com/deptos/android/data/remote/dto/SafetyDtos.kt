package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DeleteCheckDto(
    val resource: String = "",
    val id: Int = 0,
    val name: String = "",
    val blocked: Boolean = false,
    val reason: String? = null,
    val counts: Map<String, Int> = emptyMap(),
)

@Serializable
data class DuplicateMatchDto(
    val id: Int = 0,
    val name: String = "",
    @SerialName("tax_id") val taxId: String? = null,
)

@Serializable
data class DuplicateWarningDto(
    val fields: List<String> = emptyList(),
    val matches: List<DuplicateMatchDto> = emptyList(),
    val message: String = "",
)
