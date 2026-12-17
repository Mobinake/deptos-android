package com.deptos.android.domain.repository

import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailSendRequest
import kotlinx.coroutines.flow.Flow

interface EmailRepository {
    fun observeEmails(tenantId: Int? = null): Flow<List<EmailLog>>

    suspend fun refresh(tenantId: Int? = null): Result<Unit>

    suspend fun send(request: EmailSendRequest): Result<EmailLog>

    suspend fun testSmtp(toEmail: String?): Result<Unit>
}
