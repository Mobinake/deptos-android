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
