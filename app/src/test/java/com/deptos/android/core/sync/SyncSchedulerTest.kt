package com.deptos.android.core.sync

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncSchedulerTest {
    @Test
    fun `requestSync registra el error si no puede programar el trabajo`() {
        ShadowLog.clear()
        val base: Context = ApplicationProvider.getApplicationContext()
        val broken = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context {
                throw IllegalStateException("WorkManager no disponible")
            }
        }

        SyncScheduler(broken).requestSync()

        val warnings = ShadowLog.getLogs().filter { it.tag == SyncWorker.TAG }
        assertTrue(warnings.isNotEmpty())
        assertTrue(warnings.any { it.throwable != null })
    }
}
