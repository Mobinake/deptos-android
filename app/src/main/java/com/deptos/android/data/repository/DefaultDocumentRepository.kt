package com.deptos.android.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.deptos.android.core.files.DocumentFileTooLargeException
import com.deptos.android.core.files.DocumentFiles
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.DocumentDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.DocumentDto
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentDraft
import com.deptos.android.domain.model.DocumentKind
import com.deptos.android.domain.repository.DocumentRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.withContext

@Singleton
class DefaultDocumentRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val api: DeptosApi,
    private val dao: DocumentDao,
) : DocumentRepository {
    override fun observeDocuments(
        tenantId: Int?,
        kind: DocumentKind?,
        query: String,
    ): Flow<List<Document>> = dao.observeAll().map { rows ->
        val trimmed = query.trim()
        rows.asSequence()
            .map { it.toDomain() }
            .filter { tenantId == null || it.tenantId == tenantId }
            .filter { kind == null || it.kind == kind }
            .filter {
                trimmed.isEmpty() ||
                    it.name.contains(trimmed, ignoreCase = true) ||
                    it.text.orEmpty().contains(trimmed, ignoreCase = true)
            }
            .toList()
    }

    override fun observeAll(): Flow<List<Document>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun refresh(tenantId: Int?): Result<Unit> = apiCall {
        var offset = 0
        while (true) {
            val page = api.documents(limit = PAGE_SIZE, offset = offset, tenantId = tenantId)
            if (page.items.isNotEmpty()) {
                dao.upsertAll(page.items.map { it.toEntity() })
            }
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total || offset >= MAX_ITEMS) break
        }
        Unit
    }

    override suspend fun createText(draft: DocumentDraft): Result<Document> = apiCall {
        val dto = api.uploadDocument(
            name = draft.name.trim().toTextPart(),
            kind = DocumentKind.TEXT.wire.toTextPart(),
            tenantId = draft.tenantId?.toString()?.toTextPart(),
            text = draft.text?.toTextPart(),
            expiryDate = draft.expiryDate?.trim()?.takeIf { it.isNotEmpty() }?.toTextPart(),
            file = null,
        )
        dao.upsert(dto.toEntity())
        dto.toEntity().toDomain()
    }

    override suspend fun uploadFile(
        uri: Uri,
        name: String,
        tenantId: Int?,
        expiryDate: String?,
    ): Result<Document> {
        val localFile = try {
            withContext(Dispatchers.IO) {
                val display = DocumentFiles.displayName(context, uri, name.trim().ifBlank { "documento" })
                val candidate = name.trim().ifBlank { display }
                val resolvedName = if (DocumentFiles.extensionOf(candidate).isBlank()) display else candidate
                val extension = DocumentFiles.extensionOf(resolvedName)
                if (!DocumentFiles.isAllowedExtension(extension)) {
                    throw IllegalArgumentException("Tipo de archivo no permitido.")
                }
                DocumentFiles.copyUriToDocuments(context, uri, resolvedName)
            }
        } catch (error: DocumentFileTooLargeException) {
            return Result.failure(ApiFailure.Validation("El archivo supera el límite de 25 MB."))
        } catch (error: IllegalArgumentException) {
            return Result.failure(ApiFailure.Validation(error.message ?: "Tipo de archivo no permitido."))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            Log.w(TAG, "No se pudo leer el archivo seleccionado", error)
            return Result.failure(ApiFailure.Server(0, "No se pudo leer el archivo seleccionado."))
        }
        return apiCall {
            val mimeType = DocumentFiles.mimeTypeFor(localFile.name)
            val filePart = MultipartBody.Part.createFormData(
                "file",
                localFile.name,
                localFile.asRequestBody(mimeType.toMediaType()),
            )
            val dto = api.uploadDocument(
                name = localFile.name.toTextPart(),
                kind = DocumentKind.FILE.wire.toTextPart(),
                tenantId = tenantId?.toString()?.toTextPart(),
                text = null,
                expiryDate = expiryDate?.trim()?.takeIf { it.isNotEmpty() }?.toTextPart(),
                file = filePart,
            )
            dao.upsert(dto.toEntity())
            dto.toEntity().toDomain()
        }
    }

    override suspend fun update(
        id: Int,
        name: String?,
        expiryDate: String?,
        text: String?,
    ): Result<Document> = apiCall {
        val patch: JsonObject = buildJsonObject {
            name?.trim()?.takeIf { it.isNotEmpty() }?.let { put("name", it) }
            expiryDate?.trim()?.takeIf { it.isNotEmpty() }?.let { put("expiry_date", it) }
            text?.let { put("text", it) }
        }
        val dto = api.updateDocument(id, patch)
        dao.upsert(dto.toEntity())
        dto.toEntity().toDomain()
    }

    override suspend fun delete(id: Int): Result<Unit> = apiCall {
        api.deleteDocument(id)
        dao.deleteByIds(listOf(id))
    }

    override suspend fun download(document: Document): Result<File> {
        val body = try {
            api.downloadDocument(document.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            return Result.failure(error.toApiFailure())
        }
        return try {
            val target = withContext(Dispatchers.IO) {
                val dir = DocumentFiles.documentsDir(context)
                val file = localFile(document)
                val temp = File(dir, "${file.name}${DocumentFiles.TEMP_SUFFIX}")
                try {
                    body.use { responseBody ->
                        temp.outputStream().use { output -> responseBody.byteStream().copyTo(output) }
                    }
                    if (!temp.renameTo(file)) {
                        temp.copyTo(file, overwrite = true)
                        temp.delete()
                    }
                } catch (error: Throwable) {
                    temp.delete()
                    throw error
                }
                file
            }
            Result.success(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(TAG, "No se pudo guardar el documento en el dispositivo", error)
            Result.failure(ApiFailure.Server(0, SAVE_ERROR_MESSAGE))
        }
    }

    override fun localFile(document: Document): File =
        DocumentFiles.targetFile(context, resolveFileName(document))

    override suspend fun applyPull(documents: List<DocumentDto>, removedIds: List<Int>) {
        if (documents.isNotEmpty()) dao.upsertAll(documents.map { it.toEntity() })
        if (removedIds.isNotEmpty()) dao.deleteByIds(removedIds)
    }

    private fun resolveFileName(document: Document): String {
        val raw = document.name.trim().ifBlank { "documento-${document.id}" }
        if (DocumentFiles.extensionOf(raw).isNotBlank()) return raw
        val extension = when (document.mimeType?.lowercase()) {
            "application/pdf" -> "pdf"
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            else -> null
        }
        return if (extension != null) "$raw.$extension" else raw
    }

    private fun String.toTextPart(): RequestBody = toRequestBody(TEXT_PLAIN)

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private companion object {
        const val TAG = "DefaultDocumentRepository"
        const val SAVE_ERROR_MESSAGE = "No se pudo guardar el documento en el dispositivo."
        const val PAGE_SIZE = 200
        const val MAX_ITEMS = 1000
        val TEXT_PLAIN = "text/plain; charset=utf-8".toMediaType()
    }
}
