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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

internal fun bindSessionSync(
    scope: CoroutineScope,
    stateFlow: Flow<SessionState>,
    bootstrap: suspend () -> Unit = {},
    onLoggedInTransition: () -> Unit,
): Job = scope.launch {
    bootstrap()
    stateFlow
        .distinctUntilChangedBy { it is SessionState.LoggedIn }
        .collect { state ->
            if (state is SessionState.LoggedIn) {
                onLoggedInTransition()
            }
        }
}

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
        bindSessionSync(
            scope = appScope,
            stateFlow = auth.state,
            bootstrap = { auth.bootstrap() },
        ) {
            syncScheduler.requestSync()
            syncScheduler.requestPeriodicSync()
            notificationScheduler.schedulePeriodic()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
