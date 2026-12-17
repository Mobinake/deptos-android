package com.deptos.android.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.DocumentEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.local.TenantEntity
import com.deptos.android.domain.model.SyncStatus
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationWorkerTest {
    private lateinit var application: Application
    private lateinit var database: DeptosDatabase
    private val today = LocalDate.now()

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(application, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun buildWorker(): NotificationWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = if (workerClassName == NotificationWorker::class.java.name) {
                NotificationWorker(
                    appContext,
                    workerParameters,
                    database.tenantDao(),
                    database.propertyDao(),
                    database.leaseDao(),
                    database.documentDao(),
                    database.notificationLogDao(),
                )
            } else {
                null
            }
        }
        val builder: TestListenableWorkerBuilder<NotificationWorker> =
            TestListenableWorkerBuilder.from(application, NotificationWorker::class.java)
        return builder.setWorkerFactory(factory).build()
    }

    private suspend fun seedTenant(endDate: String = today.plusDays(1).toString()) {
        database.tenantDao().upsert(
            TenantEntity(
                localId = "tenant-21",
                serverId = 21,
                leaseId = 3,
                name = "Ana",
                beginDate = "2026-01-01",
                endDate = endDate,
                status = "active",
                createdAt = "2026-01-01T10:00:00Z",
                updatedAt = "2026-01-01T10:00:00Z",
            ),
        )
    }

    private suspend fun seedDocument(
        id: Int = 4,
        name: String = "Contrato.pdf",
        expiryDate: String = today.plusDays(2).toString(),
    ) {
        database.documentDao().upsert(
            DocumentEntity(
                id = id,
                realmId = 10,
                tenantId = 21,
                name = name,
                kind = "file",
                expiryDate = expiryDate,
                createdAt = "2026-01-01T10:00:00Z",
                updatedAt = "2026-01-01T10:00:00Z",
            ),
        )
    }

    private suspend fun seedConflict() {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "property-10",
                serverId = 10,
                name = "Depto Centro",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.FAILED_CONFLICT.wire,
                createdAt = "2026-01-01T10:00:00Z",
                updatedAt = "2026-01-01T10:00:00Z",
            ),
        )
    }

    private fun notificationManager(): NotificationManager =
        application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Test
    fun `permiso denegado devuelve success sin postear ni registrar alertas`() = runBlocking {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        seedTenant()
        seedDocument()
        seedConflict()

        val result = buildWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(shadowOf(notificationManager()).allNotifications.isEmpty())
        assertFalse(database.notificationLogDao().exists("contract-21-${today.plusDays(1)}"))
        assertFalse(database.notificationLogDao().exists("document-4-${today.plusDays(2)}"))
        assertFalse(database.notificationLogDao().exists("sync-conflict-$today"))
    }

    @Test
    fun `postea alertas de contrato documento y conflicto y las registra`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val endDate = today.plusDays(1).toString()
        val expiryDate = today.plusDays(2).toString()
        seedTenant(endDate)
        seedDocument(expiryDate = expiryDate)
        seedConflict()

        val result = buildWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val notifications = shadowOf(notificationManager()).allNotifications
        assertEquals(3, notifications.size)
        val titles = notifications.map { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }
        assertTrue(titles.contains("Contrato próximo a vencer"))
        assertTrue(titles.contains("Documento por vencer"))
        assertTrue(titles.contains("Conflictos de sincronización"))

        assertTrue(database.notificationLogDao().exists("contract-21-$endDate"))
        assertTrue(database.notificationLogDao().exists("document-4-$expiryDate"))
        assertTrue(database.notificationLogDao().exists("sync-conflict-$today"))
    }

    @Test
    fun `deduplicacion entre ejecuciones usa notification_log`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        seedTenant()
        seedDocument()
        seedConflict()

        buildWorker().doWork()
        assertEquals(3, shadowOf(notificationManager()).allNotifications.size)

        val second = buildWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), second)
        assertEquals(3, shadowOf(notificationManager()).allNotifications.size)

        seedDocument(id = 5, name = "Recibo.pdf", expiryDate = today.toString())
        val third = buildWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), third)
        assertEquals(4, shadowOf(notificationManager()).allNotifications.size)
        assertTrue(database.notificationLogDao().exists("document-5-$today"))
        assertTrue(database.notificationLogDao().exists("document-4-${today.plusDays(2)}"))
    }
}
