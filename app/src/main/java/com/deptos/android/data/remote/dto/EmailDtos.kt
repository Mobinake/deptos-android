package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class EmailSendDto(
    @SerialName("tenant_id") val tenantId: Int? = null,
    @SerialName("to_email") val toEmail: String,
    val subject: String,
    val body: String,
    @SerialName("template_id") val templateId: Int? = null,
    @SerialName("document_id") val documentId: Int? = null,
    val kind: String = "rent_notice",
)

@Serializable
data class EmailLogDto(
    val id: Int,
    @SerialName("realm_id") val realmId: Int,
    @SerialName("tenant_id") val tenantId: Int? = null,
    @SerialName("template_id") val templateId: Int? = null,
    @SerialName("document_id") val documentId: Int? = null,
    @SerialName("to_email") val toEmail: String,
    val subject: String,
    val body: String? = null,
    val kind: String = "rent_notice",
    val status: String = "failed",
    val error: String? = null,
    @SerialName("sent_at") val sentAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class SmtpTestRequestDto(
    @SerialName("to_email") val toEmail: String? = null,
)

@Serializable
data class SmtpTestResponseDto(
    val status: String = "",
)
