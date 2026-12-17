package com.deptos.android.core.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationGateTest {
    @Test
    fun `politica exige permiso runtime desde android 13`() {
        assertFalse(NotificationPolicy.canNotify(sdkInt = 33, permissionGranted = false, notificationsEnabled = true))
        assertTrue(NotificationPolicy.canNotify(sdkInt = 33, permissionGranted = true, notificationsEnabled = true))
        assertFalse(NotificationPolicy.canNotify(sdkInt = 34, permissionGranted = true, notificationsEnabled = false))
        assertTrue(NotificationPolicy.canNotify(sdkInt = 32, permissionGranted = false, notificationsEnabled = true))
        assertFalse(NotificationPolicy.canNotify(sdkInt = 32, permissionGranted = true, notificationsEnabled = false))
    }

    @Test
    fun `sin permiso no postea ni lanza excepcion`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(NotificationGate.isPermissionGranted(application))
        assertFalse(NotificationGate.canPost(application))
        assertFalse(NotificationGate.notify(application, 1, "Título", "Cuerpo"))
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }

    @Test
    fun `con permiso crea el canal y postea la notificacion`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertTrue(NotificationGate.isPermissionGranted(application))
        assertTrue(NotificationGate.canPost(application))

        NotificationGate.ensureChannel(application)
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(NotificationGate.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("Recordatorios de Deptos", channel.name.toString())

        assertTrue(NotificationGate.notify(application, 7, "Contrato próximo a vencer", "Ana vence mañana"))
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun `ensureChannel es idempotente y respeta el canal existente`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(NotificationGate.CHANNEL_ID)
        val existing = NotificationChannel(
            NotificationGate.CHANNEL_ID,
            "Canal propio",
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(existing)

        NotificationGate.ensureChannel(application)
        NotificationGate.ensureChannel(application)

        val channel = manager.getNotificationChannel(NotificationGate.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("Canal propio", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertEquals(1, shadowOf(manager).notificationChannels.size)
    }

    @Test
    fun `ensureChannel crea el canal una sola vez en 26 mas`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(NotificationGate.CHANNEL_ID)

        NotificationGate.ensureChannel(application)
        NotificationGate.ensureChannel(application)

        val channel = manager.getNotificationChannel(NotificationGate.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("Recordatorios de Deptos", channel.name.toString())
        assertEquals(1, shadowOf(manager).notificationChannels.size)
    }

    @Test
    @Config(sdk = [32])
    fun `sdk 32 sin permiso runtime permite notificar`() {
        val application = ApplicationProvider.getApplicationContext<Application>()

        assertTrue(NotificationGate.isPermissionGranted(application))
        assertTrue(NotificationGate.canPost(application))

        NotificationGate.ensureChannel(application)
        assertTrue(NotificationGate.notify(application, 8, "Aviso", "Vence mañana"))
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }
}
