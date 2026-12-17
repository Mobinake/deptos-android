package com.deptos.android.core.notifications

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationGateLegacyTest {
    @Test
    fun `ensureChannel es no-op antes de android O`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(NotificationGate.CHANNEL_ID)
        assertNull(manager.getNotificationChannel(NotificationGate.CHANNEL_ID))
        val sdk = Build.VERSION.SDK_INT
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 25)
            assertEquals(25, Build.VERSION.SDK_INT)

            NotificationGate.ensureChannel(application)

            assertNull(manager.getNotificationChannel(NotificationGate.CHANNEL_ID))
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        }
    }
}
