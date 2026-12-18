package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PageDto<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
)

@Serializable
data class PropertyDto(
    val id: Int,
    val name: String,
    val type: String,
    val description: String? = null,
    val surface: String? = null,
    val phone: String? = null,
    val digicode: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @SerialName("zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val price: String? = null,
    val status: String = "vacant",
    @SerialName("parent_id") val parentId: Int? = null,
    val floor: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("duplicate_warning") val duplicateWarning: DuplicateWarningDto? = null,
)

@Serializable
data class PropertyWriteDto(
    val name: String,
    val type: String,
    val description: String? = null,
    val surface: String? = null,
    val phone: String? = null,
    val digicode: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @SerialName("zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val price: String? = null,
    @SerialName("parent_id") val parentId: Int? = null,
    val floor: String? = null,
)
