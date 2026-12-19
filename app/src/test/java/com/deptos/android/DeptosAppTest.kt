package com.deptos.android

import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.ownerUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeptosAppTest {
    @Test
    fun `bindSessionSync dispara sync una vez por cada transicion a LoggedIn`() =
        runTest(UnconfinedTestDispatcher()) {
            val state = MutableStateFlow<SessionState>(SessionState.Loading)
            val cachedUser = ownerUser(id = 1)
            val freshUser = cachedUser.copy(firstname = "Fresh")
            var syncRequests = 0

            val job = bindSessionSync(
                scope = backgroundScope,
                stateFlow = state,
                onLoggedInTransition = { syncRequests++ },
            )

            assertEquals(0, syncRequests)

            state.value = SessionState.LoggedIn(cachedUser)
            assertEquals(1, syncRequests)

            state.value = SessionState.LoggedIn(freshUser)
            assertEquals(1, syncRequests)

            state.value = SessionState.LoggedOut
            assertEquals(1, syncRequests)

            state.value = SessionState.LoggedIn(freshUser)
            assertEquals(2, syncRequests)

            state.value = SessionState.LoggedOut
            assertEquals(2, syncRequests)

            job.cancel()
        }

    @Test
    fun `bindSessionSync ejecuta bootstrap antes de sincronizar`() =
        runTest(UnconfinedTestDispatcher()) {
            val events = mutableListOf<String>()
            val state = MutableStateFlow<SessionState>(SessionState.Loading)

            val job = bindSessionSync(
                scope = backgroundScope,
                stateFlow = state,
                bootstrap = {
                    events += "bootstrap"
                    state.value = SessionState.LoggedIn(ownerUser())
                },
                onLoggedInTransition = { events += "sync" },
            )

            assertEquals(listOf("bootstrap", "sync"), events)
            job.cancel()
        }
}
