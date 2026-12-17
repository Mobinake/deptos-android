package com.deptos.android.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

@Implements(NotificationManager::class)
class ThrowingNotificationManagerShadow : ShadowNotificationManager() {
    @Implementation
    public override fun notify(id: Int, notification: Notification?) {
        throw SecurityException("POST_NOTIFICATIONS denegado por el sistema")
    }

    @Implementation
    public override fun notify(tag: String?, id: Int, notification: Notification?) {
        throw SecurityException("POST_NOTIFICATIONS denegado por el sistema")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ThrowingNotificationManagerShadow::class])
class NotificationGateSecurityTest {
    @Test
    fun `notify captura SecurityException y devuelve false`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val posted = NotificationGate.notify(application, 1, "Título", "Cuerpo")

        assertFalse(posted)
    }
}
