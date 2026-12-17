package com.deptos.android.domain.model

enum class TemplateKind(val wire: String) {
    TEXT("text"),
    FILE_DESCRIPTOR("file_descriptor"),
    ;

    companion object {
        fun fromWire(value: String?): TemplateKind =
            entries.firstOrNull { it.wire == value } ?: TEXT
    }
}

data class Template(
    val id: Int,
    val realmId: Int,
    val name: String,
    val description: String? = null,
    val kind: TemplateKind = TemplateKind.TEXT,
    val text: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class TemplateDraft(
    val name: String,
    val description: String? = null,
    val kind: TemplateKind = TemplateKind.TEXT,
    val text: String? = null,
)

enum class DocumentKind(val wire: String) {
    TEXT("text"),
    FILE("file"),
    ;

    companion object {
        fun fromWire(value: String?): DocumentKind =
            entries.firstOrNull { it.wire == value } ?: TEXT
    }
}

data class Document(
    val id: Int,
    val realmId: Int,
    val tenantId: Int? = null,
    val name: String,
    val kind: DocumentKind = DocumentKind.TEXT,
    val text: String? = null,
    val mimeType: String? = null,
    val fileSize: Int? = null,
    val expiryDate: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class DocumentDraft(
    val name: String,
    val tenantId: Int? = null,
    val kind: DocumentKind = DocumentKind.TEXT,
    val text: String? = null,
    val expiryDate: String? = null,
)

enum class EmailKind(val wire: String) {
    RENT_NOTICE("rent_notice"),
    RECEIPT("receipt"),
    TEST("test"),
    ;

    companion object {
        fun fromWire(value: String?): EmailKind =
            entries.firstOrNull { it.wire == value } ?: RENT_NOTICE
    }
}

enum class EmailStatus(val wire: String) {
    SENT("sent"),
    FAILED("failed"),
    ;

    companion object {
        fun fromWire(value: String?): EmailStatus =
            entries.firstOrNull { it.wire == value } ?: FAILED
    }
}

data class EmailLog(
    val id: Int,
    val realmId: Int,
    val tenantId: Int? = null,
    val templateId: Int? = null,
    val documentId: Int? = null,
    val toEmail: String,
    val subject: String,
    val body: String? = null,
    val kind: EmailKind = EmailKind.RENT_NOTICE,
    val status: EmailStatus = EmailStatus.FAILED,
    val error: String? = null,
    val sentAt: String? = null,
    val createdAt: String = "",
)

data class EmailSendRequest(
    val tenantId: Int? = null,
    val toEmail: String,
    val subject: String,
    val body: String,
    val templateId: Int? = null,
    val documentId: Int? = null,
    val kind: EmailKind = EmailKind.RENT_NOTICE,
)
