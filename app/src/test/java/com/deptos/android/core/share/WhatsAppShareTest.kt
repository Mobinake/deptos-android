package com.deptos.android.core.share

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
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
class WhatsAppShareTest {
    @Test
    fun `open devuelve true y lanza el intent cuando hay actividad`() {
        val application = ApplicationProvider.getApplicationContext<Application>()

        val opened = WhatsAppShare.open(application, "https://wa.me/595981123456?text=Hola")

        assertTrue(opened)
        val started = shadowOf(application).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://wa.me/595981123456?text=Hola", started.dataString)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `open devuelve false sin crash cuando no hay app para abrir el link`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val throwingContext = object : ContextWrapper(application) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No hay app para wa.me")
            }
        }

        val opened = WhatsAppShare.open(throwingContext, "https://wa.me/595981123456?text=Hola")

        assertFalse(opened)
    }

    @Test
    fun `open devuelve false cuando robolectric verifica actividades y no hay handler`() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).checkActivities(true)

        val opened = WhatsAppShare.open(application, "https://wa.me/595981123456?text=Hola")

        assertFalse(opened)
    }
}
