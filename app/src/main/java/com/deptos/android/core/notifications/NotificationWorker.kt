package com.deptos.android.core.notifications

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deptos.android.data.local.DocumentDao
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.NotificationLogDao
import com.deptos.android.data.local.NotificationLogEntity
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.TenantDao
import com.deptos.android.domain.model.SyncStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class NotificationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val tenantDao: TenantDao,
    private val propertyDao: PropertyDao,
    private val leaseDao: LeaseDao,
    private val documentDao: DocumentDao,
    private val notificationLogDao: NotificationLogDao,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!NotificationGate.canPost(context)) return Result.success()
        val tenants = tenantDao.all()
        val documents = documentDao.all()
        val conflictStatus = SyncStatus.FAILED_CONFLICT.wire
        val conflicts = propertyDao.all().count { it.syncStatus == conflictStatus } +
            leaseDao.all().count { it.syncStatus == conflictStatus } +
            tenants.count { it.syncStatus == conflictStatus }
        val alerts = ExpiryAlerts.build(
            today = LocalDate.now(),
            tenants = tenants.map { tenant ->
                TenantAlertInput(
                    tenantId = tenant.serverId,
                    name = tenant.name,
                    endDate = tenant.endDate,
                    status = tenant.status,
                    terminationDate = tenant.terminationDate,
                )
            },
            documents = documents.map { document ->
                DocumentAlertInput(
                    id = document.id,
                    name = document.name,
                    expiryDate = document.expiryDate,
                )
            },
            conflictCount = conflicts,
        )
        NotificationGate.ensureChannel(context)
        alerts.forEach { alert ->
            if (notificationLogDao.exists(alert.key)) return@forEach
            val posted = NotificationGate.notify(
                context = context,
                id = alert.key.hashCode(),
                title = alert.title,
                body = alert.body,
            )
            if (posted) {
                notificationLogDao.insert(
                    NotificationLogEntity(
                        alertKey = alert.key,
                        kind = alert.kind.wire,
                        title = alert.title,
                        body = alert.body,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        return Result.success()
    }

    companion object {
        const val PERIODIC_NAME = "deptos-notifications-periodic"
        const val TAG = "NotificationScheduler"
    }
}

@Singleton
class NotificationScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun schedulePeriodic() {
        try {
            val request = PeriodicWorkRequestBuilder<NotificationWorker>(24, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NotificationWorker.PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        } catch (error: Exception) {
            Log.w(NotificationWorker.TAG, "No se pudo programar las notificaciones", error)
        }
    }
}
