package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "properties")
data class PropertyEntity(
    @PrimaryKey @ColumnInfo(name = "local_id") val localId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    val name: String,
    val type: String,
    val description: String? = null,
    val surface: String? = null,
    val phone: String? = null,
    val digicode: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @ColumnInfo(name = "zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val price: String? = null,
    val status: String = "vacant",
    @ColumnInfo(name = "parent_id") val parentId: Int? = null,
    val floor: String? = null,
    @ColumnInfo(name = "sync_status") val syncStatus: String = "SYNCED",
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "leases")
data class LeaseEntity(
    @PrimaryKey @ColumnInfo(name = "local_id") val localId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    val name: String,
    val description: String? = null,
    @ColumnInfo(name = "number_of_terms") val numberOfTerms: Int,
    @ColumnInfo(name = "time_range") val timeRange: String,
    val active: Boolean = true,
    @ColumnInfo(name = "auto_renew") val autoRenew: Boolean = false,
    @ColumnInfo(name = "sync_status") val syncStatus: String = "SYNCED",
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "pending_sync_ops")
data class PendingSyncOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "local_id") val localId: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    val operation: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "idempotency_key") val idempotencyKey: String,
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "dispatched_at") val dispatchedAt: Long? = null,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
)

@Dao
interface PropertyDao {
    @Query(
        """
        SELECT * FROM properties
        WHERE (:query = ''
            OR name LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(description, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(city, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(street1, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(floor, '') LIKE '%' || :query || '%' COLLATE NOCASE)
          AND (:kind IS NULL OR type = :kind)
        ORDER BY name COLLATE NOCASE ASC
        """,
    )
    fun observeFiltered(query: String, kind: String?): Flow<List<PropertyEntity>>

    @Query("SELECT * FROM properties WHERE local_id = :localId")
    fun observeByLocalId(localId: String): Flow<PropertyEntity?>

    @Query("SELECT * FROM properties WHERE local_id = :localId")
    suspend fun byLocalId(localId: String): PropertyEntity?

    @Query("SELECT * FROM properties WHERE server_id = :serverId")
    suspend fun byServerId(serverId: Int): PropertyEntity?

    @Query("SELECT * FROM properties ORDER BY name COLLATE NOCASE ASC")
    suspend fun all(): List<PropertyEntity>

    @Query(
        """
        SELECT * FROM properties
        WHERE name LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(description, '') LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(city, '') LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(street1, '') LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY name COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    fun search(query: String, limit: Int): Flow<List<PropertyEntity>>

    @Query("SELECT * FROM properties ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PropertyEntity>>

    @Upsert
    suspend fun upsert(entity: PropertyEntity)

    @Query("UPDATE properties SET status = :status WHERE server_id IN (:serverIds) AND status != :status")
    suspend fun updateStatusForServerIds(serverIds: List<Int>, status: String)

    @Query("UPDATE properties SET parent_id = NULL WHERE parent_id = :buildingServerId")
    suspend fun clearParentId(buildingServerId: Int)

    @Query("DELETE FROM properties WHERE local_id = :localId")
    suspend fun deleteByLocalId(localId: String)

    @Query("DELETE FROM properties")
    suspend fun clear()
}

@Dao
interface LeaseDao {
    @Query(
        """
        SELECT * FROM leases
        WHERE (:active IS NULL OR active = :active)
        ORDER BY name COLLATE NOCASE ASC
        """,
    )
    fun observeFiltered(active: Boolean?): Flow<List<LeaseEntity>>

    @Query("SELECT * FROM leases WHERE local_id = :localId")
    fun observeByLocalId(localId: String): Flow<LeaseEntity?>

    @Query("SELECT * FROM leases WHERE local_id = :localId")
    suspend fun byLocalId(localId: String): LeaseEntity?

    @Query("SELECT * FROM leases WHERE server_id = :serverId")
    suspend fun byServerId(serverId: Int): LeaseEntity?

    @Query("SELECT * FROM leases ORDER BY name COLLATE NOCASE ASC")
    suspend fun all(): List<LeaseEntity>

    @Query(
        """
        SELECT * FROM leases
        WHERE name LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(description, '') LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY name COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    fun search(query: String, limit: Int): Flow<List<LeaseEntity>>

    @Upsert
    suspend fun upsert(entity: LeaseEntity)

    @Query("DELETE FROM leases WHERE local_id = :localId")
    suspend fun deleteByLocalId(localId: String)

    @Query("DELETE FROM leases")
    suspend fun clear()
}

@Dao
interface PendingSyncOpDao {
    @Query("SELECT * FROM pending_sync_ops ORDER BY id ASC")
    suspend fun allFifo(): List<PendingSyncOpEntity>

    @Query("SELECT COUNT(*) FROM pending_sync_ops")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM pending_sync_ops WHERE id > :afterId ORDER BY id ASC LIMIT 1")
    suspend fun nextOpAfter(afterId: Long): PendingSyncOpEntity?

    @Query("SELECT MAX(id) FROM pending_sync_ops")
    suspend fun maxId(): Long?

    @Query("SELECT * FROM pending_sync_ops WHERE local_id = :localId ORDER BY id DESC LIMIT 1")
    suspend fun latestForLocal(localId: String): PendingSyncOpEntity?

    @Insert
    suspend fun insert(op: PendingSyncOpEntity): Long

    @Update
    suspend fun update(op: PendingSyncOpEntity)

    @Query("DELETE FROM pending_sync_ops WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_sync_ops WHERE id = :id AND payload_json = :payloadJson")
    suspend fun deleteIfPayloadMatches(id: Long, payloadJson: String): Int

    @Query(
        "UPDATE pending_sync_ops SET retry_count = :retryCount, last_error = :lastError " +
            "WHERE id = :id AND payload_json = :payloadJson",
    )
    suspend fun updateFailureIfPayloadMatches(
        id: Long,
        payloadJson: String,
        retryCount: Int,
        lastError: String?,
    ): Int

    @Query(
        "UPDATE pending_sync_ops SET last_error = :lastError, retry_count = 0, dispatched_at = NULL " +
            "WHERE id = :id AND payload_json = :payloadJson",
    )
    suspend fun updateErrorIfPayloadMatches(id: Long, payloadJson: String, lastError: String?): Int

    @Query("UPDATE pending_sync_ops SET operation = :operation WHERE id = :id")
    suspend fun updateOperation(id: Long, operation: String)

    @Query("UPDATE pending_sync_ops SET dispatched_at = :dispatchedAt WHERE id = :id AND dispatched_at IS NULL")
    suspend fun markDispatched(id: Long, dispatchedAt: Long)

    @Query(
        "UPDATE pending_sync_ops SET dispatched_at = :dispatchedAt " +
            "WHERE id = :id AND payload_json = :payloadJson",
    )
    suspend fun markDispatched(id: Long, dispatchedAt: Long, payloadJson: String): Int

    @Query("UPDATE pending_sync_ops SET payload_json = :payloadJson, retry_count = 0, last_error = NULL WHERE id = :id")
    suspend fun replacePayload(id: Long, payloadJson: String): Int

    @Query("DELETE FROM pending_sync_ops WHERE local_id = :localId AND operation = 'UPDATE'")
    suspend fun deleteUpdatesForLocal(localId: String)

    @Query("UPDATE pending_sync_ops SET server_id = :serverId, payload_json = :payloadJson WHERE id = :id")
    suspend fun assignServerId(id: Long, serverId: Int, payloadJson: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM pending_sync_ops WHERE local_id = :localId AND operation = 'DELETE')")
    suspend fun hasPendingDeleteForLocal(localId: String): Boolean

    @Query("DELETE FROM pending_sync_ops WHERE local_id = :localId")
    suspend fun deleteForLocal(localId: String)

    @Query("SELECT * FROM pending_sync_ops WHERE local_id = :localId ORDER BY id ASC")
    suspend fun opsForLocal(localId: String): List<PendingSyncOpEntity>

    @Query("SELECT * FROM pending_sync_ops WHERE entity_type = :entityType AND operation = 'DELETE'")
    suspend fun pendingDeletes(entityType: String): List<PendingSyncOpEntity>

    @Query("DELETE FROM pending_sync_ops")
    suspend fun clear()
}
