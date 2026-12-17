package com.deptos.android.domain.repository

import android.net.Uri
import com.deptos.android.data.remote.dto.DocumentDto
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentDraft
import com.deptos.android.domain.model.DocumentKind
import java.io.File
import kotlinx.coroutines.flow.Flow

interface DocumentRepository {
    fun observeDocuments(
        tenantId: Int? = null,
        kind: DocumentKind? = null,
        query: String = "",
    ): Flow<List<Document>>

    fun observeAll(): Flow<List<Document>>

    suspend fun refresh(tenantId: Int? = null): Result<Unit>

    suspend fun createText(draft: DocumentDraft): Result<Document>

    suspend fun uploadFile(
        uri: Uri,
        name: String,
        tenantId: Int? = null,
        expiryDate: String? = null,
    ): Result<Document>

    suspend fun update(
        id: Int,
        name: String? = null,
        expiryDate: String? = null,
        text: String? = null,
    ): Result<Document>

    suspend fun delete(id: Int): Result<Unit>

    suspend fun download(document: Document): Result<File>

    fun localFile(document: Document): File

    suspend fun applyPull(documents: List<DocumentDto>, removedIds: List<Int>)
}
