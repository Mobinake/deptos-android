package com.deptos.android.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.deptos.android.domain.model.SyncEntityType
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

interface SyncStateStorage {
    suspend fun lastSyncAt(entityType: SyncEntityType): String?

    suspend fun setLastSyncAt(entityType: SyncEntityType, value: String)

    suspend fun clear(entityType: SyncEntityType) {
        clear()
    }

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

@Singleton
class SyncStateStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SyncStateStorage {
    private companion object {
        val PROPERTIES_LAST_SYNC_KEY = stringPreferencesKey("last_sync_at_properties")
        val LEASES_LAST_SYNC_KEY = stringPreferencesKey("last_sync_at_leases")
        val TENANTS_LAST_SYNC_KEY = stringPreferencesKey("last_sync_at_tenants")

        fun keyFor(entityType: SyncEntityType) = when (entityType) {
            SyncEntityType.PROPERTY -> PROPERTIES_LAST_SYNC_KEY
            SyncEntityType.LEASE -> LEASES_LAST_SYNC_KEY
            SyncEntityType.TENANT -> TENANTS_LAST_SYNC_KEY
        }
    }

    override suspend fun lastSyncAt(entityType: SyncEntityType): String? =
        context.settingsDataStore.data.first()[keyFor(entityType)]

    override suspend fun setLastSyncAt(entityType: SyncEntityType, value: String) {
        context.settingsDataStore.edit { it[keyFor(entityType)] = value }
    }

    override suspend fun clear(entityType: SyncEntityType) {
        context.settingsDataStore.edit { it.remove(keyFor(entityType)) }
    }

    override suspend fun clear() {
        context.settingsDataStore.edit { preferences ->
            preferences.remove(PROPERTIES_LAST_SYNC_KEY)
            preferences.remove(LEASES_LAST_SYNC_KEY)
            preferences.remove(TENANTS_LAST_SYNC_KEY)
        }
    }
}
