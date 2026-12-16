package com.deptos.android.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
    suspend fun generation(): Long

    suspend fun lastSyncAt(entityType: SyncEntityType): String?

    suspend fun setLastSyncAt(entityType: SyncEntityType, value: String, expectedSession: Long)

    suspend fun renewalKey(tenantLocalId: String): String?

    suspend fun setRenewalKey(tenantLocalId: String, key: String)

    suspend fun clearRenewalKey(tenantLocalId: String)

    suspend fun resetForSession(): Long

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
        val PROPERTIES_SESSION_KEY = longPreferencesKey("last_sync_session_properties")
        val LEASES_SESSION_KEY = longPreferencesKey("last_sync_session_leases")
        val TENANTS_SESSION_KEY = longPreferencesKey("last_sync_session_tenants")
        val GENERATION_KEY = longPreferencesKey("sync_generation")
        const val RENEWAL_KEY_PREFIX = "tenant_renewal_key_"

        fun renewalKeyFor(localId: String) = stringPreferencesKey(RENEWAL_KEY_PREFIX + localId)

        fun keyFor(entityType: SyncEntityType) = when (entityType) {
            SyncEntityType.PROPERTY -> PROPERTIES_LAST_SYNC_KEY
            SyncEntityType.LEASE -> LEASES_LAST_SYNC_KEY
            SyncEntityType.TENANT -> TENANTS_LAST_SYNC_KEY
        }

        fun sessionKeyFor(entityType: SyncEntityType) = when (entityType) {
            SyncEntityType.PROPERTY -> PROPERTIES_SESSION_KEY
            SyncEntityType.LEASE -> LEASES_SESSION_KEY
            SyncEntityType.TENANT -> TENANTS_SESSION_KEY
        }
    }

    override suspend fun generation(): Long =
        context.settingsDataStore.data.first()[GENERATION_KEY] ?: 0L

    override suspend fun lastSyncAt(entityType: SyncEntityType): String? {
        val prefs = context.settingsDataStore.data.first()
        val storedSession = prefs[sessionKeyFor(entityType)]
        val currentGeneration = prefs[GENERATION_KEY] ?: 0L
        if (storedSession != null && storedSession != currentGeneration) return null
        return prefs[keyFor(entityType)]
    }

    override suspend fun setLastSyncAt(entityType: SyncEntityType, value: String, expectedSession: Long) {
        context.settingsDataStore.edit { prefs ->
            val currentGeneration = prefs[GENERATION_KEY] ?: 0L
            if (expectedSession != currentGeneration) return@edit
            val storedSession = prefs[sessionKeyFor(entityType)]
            if (storedSession != null && storedSession != expectedSession) return@edit
            prefs[keyFor(entityType)] = value
            prefs[sessionKeyFor(entityType)] = expectedSession
        }
    }

    override suspend fun renewalKey(tenantLocalId: String): String? =
        context.settingsDataStore.data.first()[renewalKeyFor(tenantLocalId)]

    override suspend fun setRenewalKey(tenantLocalId: String, key: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[renewalKeyFor(tenantLocalId)] = key
        }
    }

    override suspend fun clearRenewalKey(tenantLocalId: String) {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(renewalKeyFor(tenantLocalId))
        }
    }

    override suspend fun resetForSession(): Long {
        var next = 0L
        context.settingsDataStore.edit { preferences ->
            next = (preferences[GENERATION_KEY] ?: 0L) + 1L
            preferences[GENERATION_KEY] = next
            preferences.remove(PROPERTIES_LAST_SYNC_KEY)
            preferences.remove(LEASES_LAST_SYNC_KEY)
            preferences.remove(TENANTS_LAST_SYNC_KEY)
            preferences.remove(PROPERTIES_SESSION_KEY)
            preferences.remove(LEASES_SESSION_KEY)
            preferences.remove(TENANTS_SESSION_KEY)
            preferences.asMap().keys
                .filter { it.name.startsWith(RENEWAL_KEY_PREFIX) }
                .forEach { preferences.remove(it) }
        }
        return next
    }

    override suspend fun clear(entityType: SyncEntityType) {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(keyFor(entityType))
            prefs.remove(sessionKeyFor(entityType))
        }
    }

    override suspend fun clear() {
        context.settingsDataStore.edit { preferences ->
            preferences.remove(PROPERTIES_LAST_SYNC_KEY)
            preferences.remove(LEASES_LAST_SYNC_KEY)
            preferences.remove(TENANTS_LAST_SYNC_KEY)
            preferences.remove(PROPERTIES_SESSION_KEY)
            preferences.remove(LEASES_SESSION_KEY)
            preferences.remove(TENANTS_SESSION_KEY)
            preferences.asMap().keys
                .filter { it.name.startsWith(RENEWAL_KEY_PREFIX) }
                .forEach { preferences.remove(it) }
        }
    }
}
