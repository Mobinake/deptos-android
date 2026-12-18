package com.deptos.android.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionTokensTest {
    @Test
    fun `al notificar la sesion nueva los tokens ya son los nuevos`() = runBlocking {
        val tokens = SessionTokens()
        val observed = mutableListOf<Pair<Long, String?>>()
        val collector = launch(Dispatchers.Unconfined) {
            tokens.session.collect { sessionId ->
                observed += sessionId to tokens.accessToken
            }
        }

        tokens.beginSession("token-a", "refresh-a")
        tokens.beginSession("token-b", "refresh-b")

        assertEquals(
            listOf(0L to null, 1L to "token-a", 2L to "token-b"),
            observed,
        )
        collector.cancel()
    }

    @Test
    fun `advanceSession invalida la sesion y descarta sus tokens juntos`() = runBlocking {
        val tokens = SessionTokens()
        tokens.beginSession("token-a", "refresh-a")
        val observed = mutableListOf<Pair<Long, String?>>()
        val collector = launch(Dispatchers.Unconfined) {
            tokens.session.collect { sessionId ->
                if (sessionId > 1L) observed += sessionId to tokens.accessToken
            }
        }

        val next = tokens.advanceSession()

        assertEquals(listOf(next to null), observed)
        assertNull(tokens.accessToken)
        assertNull(tokens.refreshToken)
        collector.cancel()
    }
}
