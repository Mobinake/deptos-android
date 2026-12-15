package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "realms")
data class RealmEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val currency: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "user_session")
data class UserSessionEntity(
    @PrimaryKey val id: Int,
    val email: String,
    val firstname: String,
    val lastname: String,
    @ColumnInfo(name = "realm_id") val realmId: Int,
    val role: String,
    @ColumnInfo(name = "cached_at") val cachedAt: Long,
)

@Dao
interface RealmDao {
    @Query("SELECT * FROM realms ORDER BY id LIMIT 1")
    fun observe(): Flow<RealmEntity?>

    @Query("SELECT * FROM realms WHERE id = :id")
    suspend fun byId(id: Int): RealmEntity?

    @Query("SELECT * FROM realms")
    suspend fun all(): List<RealmEntity>

    @Upsert
    suspend fun upsert(entity: RealmEntity)

    @Query("DELETE FROM realms")
    suspend fun clear()
}

@Dao
interface UserSessionDao {
    @Query("SELECT * FROM user_session LIMIT 1")
    suspend fun get(): UserSessionEntity?

    @Upsert
    suspend fun upsert(entity: UserSessionEntity)

    @Query("DELETE FROM user_session")
    suspend fun clear()
}
