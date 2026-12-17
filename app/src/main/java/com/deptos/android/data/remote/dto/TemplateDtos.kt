package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TemplateDto(
    val id: Int,
    @SerialName("realm_id") val realmId: Int,
    val name: String,
    val description: String? = null,
    val kind: String,
    val text: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class TemplateCreateDto(
    val name: String,
    val description: String? = null,
    val kind: String = "text",
    val text: String? = null,
)

@Serializable
data class TemplatePatchDto(
    val name: String? = null,
    val description: String? = null,
    val kind: String? = null,
    val text: String? = null,
)
