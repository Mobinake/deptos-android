package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction

object LocalMetaKeys {
    const val TENANT_ONLINE_EPOCH = "online_epoch_TENANT"
    const val TENANT_RENEWAL_EPOCH = "renewal_epoch_TENANT"
    const val RENT_ONLINE_EPOCH = "online_epoch_RENT"
}

@Entity(tableName = "local_meta")
data class LocalMetaEntity(
    @PrimaryKey @ColumnInfo(name = "meta_key") val key: String,
    @ColumnInfo(name = "meta_value") val value: Long,
)

@Dao
interface LocalMetaDao {
    @Query("SELECT meta_value FROM local_meta WHERE meta_key = :key")
    suspend fun value(key: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalMetaEntity)

    @Query("UPDATE local_meta SET meta_value = meta_value + 1 WHERE meta_key = :key")
    suspend fun increment(key: String): Int

    @Transaction
    suspend fun bump(key: String): Long {
        if (increment(key) > 0) return value(key) ?: 0L
        upsert(LocalMetaEntity(key = key, value = 1L))
        return 1L
    }

    suspend fun current(key: String): Long = value(key) ?: 0L

    @Query("DELETE FROM local_meta")
    suspend fun clear()
}
