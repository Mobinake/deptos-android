package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LeaseDto(
    val id: Int,
    val name: String,
    val description: String? = null,
    @SerialName("number_of_terms") val numberOfTerms: Int,
    @SerialName("time_range") val timeRange: String,
    val active: Boolean = true,
    @SerialName("auto_renew") val autoRenew: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("duplicate_warning") val duplicateWarning: DuplicateWarningDto? = null,
)

@Serializable
data class LeaseWriteDto(
    val name: String,
    val description: String? = null,
    @SerialName("number_of_terms") val numberOfTerms: Int,
    @SerialName("time_range") val timeRange: String,
    val active: Boolean = true,
    @SerialName("auto_renew") val autoRenew: Boolean = false,
)
