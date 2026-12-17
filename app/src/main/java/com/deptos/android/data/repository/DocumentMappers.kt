package com.deptos.android.data.repository

import com.deptos.android.data.local.DocumentEntity
import com.deptos.android.data.local.EmailLogEntity
import com.deptos.android.data.local.TemplateEntity
import com.deptos.android.data.remote.dto.DocumentDto
import com.deptos.android.data.remote.dto.EmailLogDto
import com.deptos.android.data.remote.dto.TemplateDto
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateKind

internal fun TemplateDto.toEntity(): TemplateEntity = TemplateEntity(
    id = id,
    realmId = realmId,
    name = name,
    description = description,
    kind = kind,
    text = text,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TemplateEntity.toDomain(): Template = Template(
    id = id,
    realmId = realmId,
    name = name,
    description = description,
    kind = TemplateKind.fromWire(kind),
    text = text,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun DocumentDto.toEntity(): DocumentEntity = DocumentEntity(
    id = id,
    realmId = realmId,
    tenantId = tenantId,
    name = name,
    kind = kind,
    text = text,
    mimeType = mimeType,
    fileSize = fileSize,
    expiryDate = expiryDate,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun DocumentEntity.toDomain(): Document = Document(
    id = id,
    realmId = realmId,
    tenantId = tenantId,
    name = name,
    kind = DocumentKind.fromWire(kind),
    text = text,
    mimeType = mimeType,
    fileSize = fileSize,
    expiryDate = expiryDate,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun EmailLogDto.toEntity(): EmailLogEntity = EmailLogEntity(
    id = id,
    realmId = realmId,
    tenantId = tenantId,
    templateId = templateId,
    documentId = documentId,
    toEmail = toEmail,
    subject = subject,
    body = body,
    kind = kind,
    status = status,
    error = error,
    sentAt = sentAt,
    createdAt = createdAt,
)

internal fun EmailLogEntity.toDomain(): EmailLog = EmailLog(
    id = id,
    realmId = realmId,
    tenantId = tenantId,
    templateId = templateId,
    documentId = documentId,
    toEmail = toEmail,
    subject = subject,
    body = body,
    kind = EmailKind.fromWire(kind),
    status = EmailStatus.fromWire(status),
    error = error,
    sentAt = sentAt,
    createdAt = createdAt,
)
