package com.deptos.android.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "deptos_settings")

interface ServerUrlStorage {
    suspend fun read(): String?

    suspend fun write(url: String)

    suspend fun clear()
}

interface OnboardingStorage {
    /** Realm con el onboarding ya completado en este dispositivo, si lo hay. */
    val completedRealmId: Flow<Int?>

    suspend fun markCompleted(realmId: Int)

    suspend fun clear()
}

@Singleton
class ServerUrlStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ServerUrlStorage {
    private companion object {
        val SERVER_URL_KEY = stringPreferencesKey("server_url")
    }

    override suspend fun read(): String? = context.settingsDataStore.data.first()[SERVER_URL_KEY]

    override suspend fun write(url: String) {
        context.settingsDataStore.edit { it[SERVER_URL_KEY] = url }
    }

    override suspend fun clear() {
        context.settingsDataStore.edit { it.remove(SERVER_URL_KEY) }
    }
}

@Singleton
class OnboardingStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : OnboardingStorage {
    private companion object {
        val ONBOARDED_REALM_KEY = intPreferencesKey("onboarded_realm_id")
    }

    override val completedRealmId: Flow<Int?> =
        context.settingsDataStore.data.map { it[ONBOARDED_REALM_KEY] }

    override suspend fun markCompleted(realmId: Int) {
        context.settingsDataStore.edit { it[ONBOARDED_REALM_KEY] = realmId }
    }

    override suspend fun clear() {
        context.settingsDataStore.edit { it.remove(ONBOARDED_REALM_KEY) }
    }
}
