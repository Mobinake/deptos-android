package com.deptos.android.data.repository

import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.TemplateDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.TemplateCreateDto
import com.deptos.android.data.remote.dto.TemplateDto
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateDraft
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.domain.repository.TemplateRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Singleton
class DefaultTemplateRepository @Inject constructor(
    private val api: DeptosApi,
    private val dao: TemplateDao,
    private val json: Json,
) : TemplateRepository {
    override fun observeTemplates(query: String, kind: TemplateKind?): Flow<List<Template>> =
        dao.observeAll().map { rows ->
            val trimmed = query.trim()
            rows.asSequence()
                .map { it.toDomain() }
                .filter { template -> kind == null || template.kind == kind }
                .filter { template ->
                    trimmed.isEmpty() ||
                        template.name.contains(trimmed, ignoreCase = true) ||
                        template.description.orEmpty().contains(trimmed, ignoreCase = true) ||
                        template.text.orEmpty().contains(trimmed, ignoreCase = true)
                }
                .toList()
        }

    override fun observeAll(): Flow<List<Template>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun refresh(): Result<Unit> = apiCall {
        var offset = 0
        while (true) {
            val page = api.templates(limit = PAGE_SIZE, offset = offset)
            if (page.items.isNotEmpty()) {
                dao.upsertAll(page.items.map { it.toEntity() })
            }
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total || offset >= MAX_ITEMS) break
        }
        Unit
    }

    override suspend fun create(draft: TemplateDraft): Result<Template> = apiCall {
        val dto = api.createTemplate(
            idempotencyKey = UUID.randomUUID().toString(),
            body = TemplateCreateDto(
                name = draft.name.trim(),
                description = draft.description?.trim()?.takeIf { it.isNotEmpty() },
                kind = draft.kind.wire,
                text = draft.text,
            ),
        )
        dao.upsertAll(listOf(dto.toEntity()))
        dto.toEntity().toDomain()
    }

    override suspend fun update(id: Int, draft: TemplateDraft): Result<Template> = apiCall {
        val patch: JsonObject = buildJsonObject {
            put("name", draft.name.trim())
            draft.description?.trim()?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
            put("kind", draft.kind.wire)
            draft.text?.let { put("text", it) }
        }
        val dto = api.updateTemplate(id, patch)
        dao.upsertAll(listOf(dto.toEntity()))
        dto.toEntity().toDomain()
    }

    override suspend fun delete(id: Int): Result<Unit> = apiCall {
        api.deleteTemplate(id)
        dao.deleteByIds(listOf(id))
    }

    override suspend fun applyPull(templates: List<TemplateDto>, removedIds: List<Int>) {
        if (templates.isNotEmpty()) dao.upsertAll(templates.map { it.toEntity() })
        if (removedIds.isNotEmpty()) dao.deleteByIds(removedIds)
    }

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val MAX_ITEMS = 2000
    }
}
