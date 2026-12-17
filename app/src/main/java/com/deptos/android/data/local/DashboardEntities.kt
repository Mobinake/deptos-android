package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

object DashboardCacheKeys {
    const val SUMMARY = "dashboard_summary"
    const val TODOS = "dashboard_todos"
}

@Entity(tableName = "dashboard_summary_cache")
data class DashboardSummaryEntity(
    @PrimaryKey @ColumnInfo(name = "cache_key") val cacheKey: String = DashboardCacheKeys.SUMMARY,
    val year: Int,
    val month: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "dashboard_todos_cache")
data class DashboardTodosEntity(
    @PrimaryKey @ColumnInfo(name = "cache_key") val cacheKey: String = DashboardCacheKeys.TODOS,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "dashboard_activity_cache")
data class DashboardActivityEntity(
    @PrimaryKey val year: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface DashboardDao {
    @Query("SELECT * FROM dashboard_summary_cache WHERE cache_key = :key LIMIT 1")
    fun observeSummary(key: String = DashboardCacheKeys.SUMMARY): Flow<DashboardSummaryEntity?>

    @Query("SELECT * FROM dashboard_summary_cache WHERE cache_key = :key LIMIT 1")
    suspend fun summary(key: String = DashboardCacheKeys.SUMMARY): DashboardSummaryEntity?

    @Upsert
    suspend fun upsertSummary(entity: DashboardSummaryEntity)

    @Query("SELECT * FROM dashboard_todos_cache WHERE cache_key = :key LIMIT 1")
    fun observeTodos(key: String = DashboardCacheKeys.TODOS): Flow<DashboardTodosEntity?>

    @Query("SELECT * FROM dashboard_todos_cache WHERE cache_key = :key LIMIT 1")
    suspend fun todos(key: String = DashboardCacheKeys.TODOS): DashboardTodosEntity?

    @Upsert
    suspend fun upsertTodos(entity: DashboardTodosEntity)

    @Query("SELECT * FROM dashboard_activity_cache WHERE year = :year LIMIT 1")
    fun observeActivity(year: Int): Flow<DashboardActivityEntity?>

    @Query("SELECT * FROM dashboard_activity_cache WHERE year = :year LIMIT 1")
    suspend fun activity(year: Int): DashboardActivityEntity?

    @Upsert
    suspend fun upsertActivity(entity: DashboardActivityEntity)

    @Query("DELETE FROM dashboard_summary_cache")
    suspend fun clearSummary()

    @Query("DELETE FROM dashboard_todos_cache")
    suspend fun clearTodos()

    @Query("DELETE FROM dashboard_activity_cache")
    suspend fun clearActivity()

    @Transaction
    suspend fun clearAll() {
        clearSummary()
        clearTodos()
        clearActivity()
    }
}
