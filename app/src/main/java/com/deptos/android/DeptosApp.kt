package com.deptos.android

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.deptos.android.core.notifications.NotificationGate
import com.deptos.android.core.notifications.NotificationScheduler
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltAndroidApp
class DeptosApp : Application(), Configuration.Provider {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var auth: AuthGateway

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var notificationScheduler: NotificationScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationGate.ensureChannel(this)
        appScope.launch {
            auth.bootstrap()
            val state = auth.state.first { it !is SessionState.Loading }
            if (state is SessionState.LoggedIn) {
                syncScheduler.requestSync()
                syncScheduler.requestPeriodicSync()
                notificationScheduler.schedulePeriodic()
            }
        }
        appScope.launch {
            auth.state.collect { state ->
                if (state is SessionState.LoggedIn) {
                    syncScheduler.requestPeriodicSync()
                    notificationScheduler.schedulePeriodic()
                }
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
