package com.deptos.android.core.session

import android.content.Context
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

    suspend fun markSignOutPending()

    suspend fun isSignOutPending(): Boolean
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
        val SIGN_OUT_PENDING_KEY = stringPreferencesKey("sign_out_pending")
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
        context.sessionDataStore.edit { it.clear() }
    }

    override suspend fun markSignOutPending() {
        context.sessionDataStore.edit { prefs ->
            prefs[SIGN_OUT_PENDING_KEY] = "true"
        }
    }

    override suspend fun isSignOutPending(): Boolean =
        context.sessionDataStore.data.first()[SIGN_OUT_PENDING_KEY] == "true"
}
