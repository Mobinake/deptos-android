package com.deptos.android.data.repository

import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.WhatsappReminders
import com.deptos.android.domain.repository.ReminderRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

@Singleton
class DefaultReminderRepository @Inject constructor(
    private val api: DeptosApi,
) : ReminderRepository {
    override suspend fun fetch(thresholds: ReminderThresholds): Result<WhatsappReminders> = try {
        val response = api.whatsappReminders(
            unpaidDays = thresholds.unpaidDays,
            contractDays = thresholds.contractDays,
            documentDays = thresholds.documentDays,
        )
        Result.success(response.toDomain())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }
}
