package com.deptos.android.domain.repository

import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.WhatsappReminders

interface ReminderRepository {
    suspend fun fetch(thresholds: ReminderThresholds): Result<WhatsappReminders>
}
