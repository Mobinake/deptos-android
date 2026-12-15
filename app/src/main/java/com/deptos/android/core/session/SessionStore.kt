package com.deptos.android.core.session

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.deptos.android.core.security.CryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val userJson: String,
)

interface SessionStorage {
    suspend fun read(): StoredSession?

    suspend fun write(session: StoredSession)

    suspend fun updateTokens(accessToken: String, refreshToken: String)

    suspend fun clearStored()

    suspend fun markSignOutPending(sessionId: Long)

    suspend fun pendingSignOutSessionId(): Long?

    suspend fun clearSignOutPending()

    suspend fun markLocalDataCleanupPending()

    suspend fun isLocalDataCleanupPending(): Boolean

    suspend fun clearLocalDataCleanupPending()
}

interface SessionCleaner {
    suspend fun clearStored()
}

private val Context.sessionDataStore by preferencesDataStore(name = "deptos_session")

@Singleton
class SessionStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val crypto: CryptoManager,
) : SessionStorage, SessionCleaner {
    private companion object {
        val ACCESS_KEY = stringPreferencesKey("access_token")
        val REFRESH_KEY = stringPreferencesKey("refresh_token")
        val USER_KEY = stringPreferencesKey("user")
        val SIGN_OUT_PENDING_KEY = stringPreferencesKey("sign_out_pending_session")
        val LOCAL_CLEANUP_PENDING_KEY = booleanPreferencesKey("local_data_cleanup_pending")
    }

    override suspend fun read(): StoredSession? {
        val prefs = context.sessionDataStore.data.first()
        val access = prefs[ACCESS_KEY]?.let(crypto::decrypt) ?: return null
        val refresh = prefs[REFRESH_KEY]?.let(crypto::decrypt) ?: return null
        val user = prefs[USER_KEY]?.let(crypto::decrypt) ?: return null
        return StoredSession(accessToken = access, refreshToken = refresh, userJson = user)
    }

    override suspend fun write(session: StoredSession) {
        context.sessionDataStore.edit { prefs ->
            prefs[ACCESS_KEY] = crypto.encrypt(session.accessToken)
            prefs[REFRESH_KEY] = crypto.encrypt(session.refreshToken)
            prefs[USER_KEY] = crypto.encrypt(session.userJson)
            prefs.remove(SIGN_OUT_PENDING_KEY)
        }
    }

    override suspend fun updateTokens(accessToken: String, refreshToken: String) {
        context.sessionDataStore.edit { prefs ->
            prefs[ACCESS_KEY] = crypto.encrypt(accessToken)
            prefs[REFRESH_KEY] = crypto.encrypt(refreshToken)
        }
    }

    override suspend fun clearStored() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(ACCESS_KEY)
            prefs.remove(REFRESH_KEY)
            prefs.remove(USER_KEY)
            prefs.remove(SIGN_OUT_PENDING_KEY)
        }
    }

    override suspend fun markSignOutPending(sessionId: Long) {
        context.sessionDataStore.edit { prefs ->
            prefs[SIGN_OUT_PENDING_KEY] = sessionId.toString()
        }
    }

    override suspend fun pendingSignOutSessionId(): Long? =
        context.sessionDataStore.data.first()[SIGN_OUT_PENDING_KEY]?.toLongOrNull()

    override suspend fun clearSignOutPending() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(SIGN_OUT_PENDING_KEY)
        }
    }

    override suspend fun markLocalDataCleanupPending() {
        context.sessionDataStore.edit { prefs ->
            prefs[LOCAL_CLEANUP_PENDING_KEY] = true
        }
    }

    override suspend fun isLocalDataCleanupPending(): Boolean =
        context.sessionDataStore.data.first()[LOCAL_CLEANUP_PENDING_KEY] ?: false

    override suspend fun clearLocalDataCleanupPending() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(LOCAL_CLEANUP_PENDING_KEY)
        }
    }
}
