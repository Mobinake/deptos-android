package com.deptos.android.domain.repository

import com.deptos.android.data.remote.dto.TemplateDto
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateDraft
import com.deptos.android.domain.model.TemplateKind
import kotlinx.coroutines.flow.Flow

interface TemplateRepository {
    fun observeTemplates(query: String = "", kind: TemplateKind? = null): Flow<List<Template>>

    fun observeAll(): Flow<List<Template>>

    suspend fun refresh(): Result<Unit>

    suspend fun create(draft: TemplateDraft): Result<Template>

    suspend fun update(id: Int, draft: TemplateDraft): Result<Template>

    suspend fun delete(id: Int): Result<Unit>

    suspend fun applyPull(templates: List<TemplateDto>, removedIds: List<Int>)
}
