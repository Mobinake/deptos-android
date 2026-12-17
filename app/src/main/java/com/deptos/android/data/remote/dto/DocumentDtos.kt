package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DocumentDto(
    val id: Int,
    @SerialName("realm_id") val realmId: Int,
    @SerialName("tenant_id") val tenantId: Int? = null,
    val name: String,
    val kind: String,
    val text: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("file_size") val fileSize: Int? = null,
    @SerialName("expiry_date") val expiryDate: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class DocumentPatchDto(
    val name: String? = null,
    @SerialName("expiry_date") val expiryDate: String? = null,
    val text: String? = null,
)
