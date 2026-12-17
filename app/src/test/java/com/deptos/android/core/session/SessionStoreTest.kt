package com.deptos.android.core.session

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.security.CryptoManager
import com.deptos.android.testing.TestData
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionStoreTest {
    /** Cifrado opaco de prueba: invertir + Base64 alcanza para comprobar que el token no queda en claro. */
    private object OpaqueCrypto : CryptoManager {
        override fun encrypt(plainText: String): String =
            Base64.encodeToString(plainText.reversed().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        override fun decrypt(payload: String): String? = runCatching {
            String(Base64.decode(payload, Base64.NO_WRAP), Charsets.UTF_8).reversed()
        }.getOrNull()
    }

    @Test
    fun `persiste la sesion cifrada en DataStore y la recupera`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = context.preferencesDataStoreFile("deptos_session_${UUID.randomUUID()}")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file },
        )
        val store = SessionStore(dataStore, OpaqueCrypto)
        try {
            store.write(
                StoredSession(
                    accessToken = TestData.accessToken,
                    refreshToken = TestData.refreshToken,
                    userJson = """{"id":1}""",
                ),
            )

            val read = store.read()
            assertEquals(TestData.accessToken, read?.accessToken)
            assertEquals(TestData.refreshToken, read?.refreshToken)

            assertTrue("DataStore debe existir en disco", file.exists())
            val raw = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse("el access token no puede quedar en claro", raw.contains(TestData.accessToken))
            assertFalse("el refresh token no puede quedar en claro", raw.contains(TestData.refreshToken))

            store.updateTokens("otro-access", "otro-refresh")
            assertEquals("otro-access", store.read()?.accessToken)

            store.markSignOutPending(7L)
            store.markLocalDataCleanupPending()
            assertEquals(7L, store.pendingSignOutSessionId())
            assertTrue(store.isLocalDataCleanupPending())

            store.clearStored()
            assertNull(store.read())
            assertNull(store.pendingSignOutSessionId())
            assertTrue(store.isLocalDataCleanupPending())

            store.clearLocalDataCleanupPending()
            assertFalse(store.isLocalDataCleanupPending())

            store.write(
                StoredSession(
                    accessToken = TestData.accessToken,
                    refreshToken = TestData.refreshToken,
                    userJson = """{"id":1}""",
                ),
            )
            store.markSignOutPending(9L)
            store.write(
                StoredSession(
                    accessToken = "nuevo-access",
                    refreshToken = "nuevo-refresh",
                    userJson = """{"id":2}""",
                ),
            )
            assertNull(store.pendingSignOutSessionId())
        } finally {
            scope.cancel()
        }
    }
}
