package com.deptos.android.data.repository

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.EmailLogDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.EmailSendDto
import com.deptos.android.data.remote.dto.SmtpTestRequestDto
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailSendRequest
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.domain.repository.EmailRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class DefaultEmailRepository @Inject constructor(
    private val api: DeptosApi,
    private val dao: EmailLogDao,
) : EmailRepository {
    override fun observeEmails(tenantId: Int?): Flow<List<EmailLog>> =
        dao.observeAll().map { rows ->
            rows.asSequence()
                .map { it.toDomain() }
                .filter { tenantId == null || it.tenantId == tenantId }
                .toList()
        }

    override suspend fun refresh(tenantId: Int?): Result<Unit> = apiCall {
        var offset = 0
        while (true) {
            val page = api.emails(limit = PAGE_SIZE, offset = offset, tenantId = tenantId)
            if (page.items.isNotEmpty()) {
                dao.upsertAll(page.items.map { it.toEntity() })
            }
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total || offset >= MAX_ITEMS) break
        }
        Unit
    }

    override suspend fun send(request: EmailSendRequest): Result<EmailLog> = apiCall {
        val dto = api.sendEmail(
            EmailSendDto(
                tenantId = request.tenantId,
                toEmail = request.toEmail.trim(),
                subject = request.subject.trim(),
                body = request.body,
                templateId = request.templateId,
                documentId = request.documentId,
                kind = request.kind.wire,
            ),
        )
        dao.upsert(dto.toEntity())
        val log = dto.toEntity().toDomain()
        if (log.status == EmailStatus.FAILED) {
            throw ApiFailure.Server(400, log.error ?: "No se pudo enviar el correo.")
        }
        log
    }

    override suspend fun testSmtp(toEmail: String?): Result<Unit> = apiCall {
        val response = api.testSmtp(
            SmtpTestRequestDto(toEmail = toEmail?.trim()?.takeIf { it.isNotEmpty() }),
        )
        if (response.status != "sent") {
            throw ApiFailure.Server(400, "No se pudo enviar el correo de prueba.")
        }
        Unit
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
        const val MAX_ITEMS = 1000
    }
}
