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

data class RenewalBaseline(
    val endDate: String,
    val updatedAt: String,
)

data class RenewalRecord(
    val key: String,
    val baseline: RenewalBaseline? = null,
    val attempts: Int = 0,
)

interface SyncStateStorage {
    suspend fun generation(): Long

    suspend fun lastSyncAt(entityType: SyncEntityType): String?

    suspend fun setLastSyncAt(entityType: SyncEntityType, value: String, expectedSession: Long)

    suspend fun onlineEpoch(entityType: SyncEntityType): Long

    suspend fun bumpOnlineEpoch(entityType: SyncEntityType)

    suspend fun renewalRecord(tenantLocalId: String): RenewalRecord?

    suspend fun saveRenewalRecord(tenantLocalId: String, record: RenewalRecord)

    suspend fun renewalKey(tenantLocalId: String): String? = renewalRecord(tenantLocalId)?.key

    suspend fun renewalBaseline(tenantLocalId: String): RenewalBaseline? =
        renewalRecord(tenantLocalId)?.baseline

    suspend fun setRenewalKey(tenantLocalId: String, key: String) {
        val current = renewalRecord(tenantLocalId)
        saveRenewalRecord(
            tenantLocalId,
            RenewalRecord(
                key = key,
                baseline = current?.baseline,
                attempts = current?.attempts ?: 0,
            ),
        )
    }

    suspend fun setRenewalBaseline(tenantLocalId: String, baseline: RenewalBaseline) {
        val current = renewalRecord(tenantLocalId) ?: return
        saveRenewalRecord(tenantLocalId, current.copy(baseline = baseline))
    }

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
        val PROPERTIES_EPOCH_KEY = longPreferencesKey("online_epoch_properties")
        val LEASES_EPOCH_KEY = longPreferencesKey("online_epoch_leases")
        val TENANTS_EPOCH_KEY = longPreferencesKey("online_epoch_tenants")
        val GENERATION_KEY = longPreferencesKey("sync_generation")
        const val RENEWAL_PREFIX = "tenant_renewal_"

        fun renewalKeyFor(localId: String) = stringPreferencesKey(RENEWAL_PREFIX + "key_" + localId)

        fun renewalEndDateFor(localId: String) = stringPreferencesKey(RENEWAL_PREFIX + "end_date_" + localId)

        fun renewalUpdatedAtFor(localId: String) = stringPreferencesKey(RENEWAL_PREFIX + "updated_at_" + localId)

        fun renewalAttemptsFor(localId: String) = intPreferencesKey(RENEWAL_PREFIX + "attempts_" + localId)

        fun epochKeyFor(entityType: SyncEntityType) = when (entityType) {
            SyncEntityType.PROPERTY -> PROPERTIES_EPOCH_KEY
            SyncEntityType.LEASE -> LEASES_EPOCH_KEY
            SyncEntityType.TENANT -> TENANTS_EPOCH_KEY
        }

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

    override suspend fun onlineEpoch(entityType: SyncEntityType): Long =
        context.settingsDataStore.data.first()[epochKeyFor(entityType)] ?: 0L

    override suspend fun bumpOnlineEpoch(entityType: SyncEntityType) {
        context.settingsDataStore.edit { prefs ->
            val key = epochKeyFor(entityType)
            prefs[key] = (prefs[key] ?: 0L) + 1L
        }
    }

    override suspend fun renewalRecord(tenantLocalId: String): RenewalRecord? {
        val prefs = context.settingsDataStore.data.first()
        val key = prefs[renewalKeyFor(tenantLocalId)] ?: return null
        val endDate = prefs[renewalEndDateFor(tenantLocalId)]
        val updatedAt = prefs[renewalUpdatedAtFor(tenantLocalId)]
        val baseline = if (endDate != null && updatedAt != null) {
            RenewalBaseline(endDate = endDate, updatedAt = updatedAt)
        } else {
            null
        }
        val attempts = prefs[renewalAttemptsFor(tenantLocalId)] ?: 0
        return RenewalRecord(key = key, baseline = baseline, attempts = attempts)
    }

    override suspend fun saveRenewalRecord(tenantLocalId: String, record: RenewalRecord) {
        context.settingsDataStore.edit { prefs ->
            prefs[renewalKeyFor(tenantLocalId)] = record.key
            val baseline = record.baseline
            if (baseline != null) {
                prefs[renewalEndDateFor(tenantLocalId)] = baseline.endDate
                prefs[renewalUpdatedAtFor(tenantLocalId)] = baseline.updatedAt
            } else {
                prefs.remove(renewalEndDateFor(tenantLocalId))
                prefs.remove(renewalUpdatedAtFor(tenantLocalId))
            }
            prefs[renewalAttemptsFor(tenantLocalId)] = record.attempts
        }
    }

    override suspend fun setRenewalKey(tenantLocalId: String, key: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[renewalKeyFor(tenantLocalId)] = key
            if (prefs[renewalEndDateFor(tenantLocalId)] == null ||
                prefs[renewalUpdatedAtFor(tenantLocalId)] == null
            ) {
                prefs.remove(renewalEndDateFor(tenantLocalId))
                prefs.remove(renewalUpdatedAtFor(tenantLocalId))
            }
        }
    }

    override suspend fun setRenewalBaseline(tenantLocalId: String, baseline: RenewalBaseline) {
        context.settingsDataStore.edit { prefs ->
            if (prefs[renewalKeyFor(tenantLocalId)] == null) return@edit
            prefs[renewalEndDateFor(tenantLocalId)] = baseline.endDate
            prefs[renewalUpdatedAtFor(tenantLocalId)] = baseline.updatedAt
        }
    }

    override suspend fun clearRenewalKey(tenantLocalId: String) {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(renewalKeyFor(tenantLocalId))
            prefs.remove(renewalEndDateFor(tenantLocalId))
            prefs.remove(renewalUpdatedAtFor(tenantLocalId))
            prefs.remove(renewalAttemptsFor(tenantLocalId))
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
                .filter { it.name.startsWith(RENEWAL_PREFIX) }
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
                .filter { it.name.startsWith(RENEWAL_PREFIX) }
                .forEach { preferences.remove(it) }
        }
    }
}
