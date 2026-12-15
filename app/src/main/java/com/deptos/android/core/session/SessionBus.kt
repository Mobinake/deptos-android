package com.deptos.android.core.session

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SessionRevocation(val sequence: Long, val sessionId: Long)

@Singleton
class SessionBus @Inject constructor() {
    private val _revoked = MutableStateFlow(SessionRevocation(0, -1))
    val revoked: StateFlow<SessionRevocation> = _revoked.asStateFlow()

    fun notifyRevoked(sessionId: Long) {
        _revoked.update { SessionRevocation(it.sequence + 1, sessionId) }
    }
}
