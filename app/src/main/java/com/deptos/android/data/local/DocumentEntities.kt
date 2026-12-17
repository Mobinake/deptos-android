package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "realm_id") val realmId: Int,
    val name: String,
    val description: String? = null,
    val kind: String,
    val text: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "realm_id") val realmId: Int,
    @ColumnInfo(name = "tenant_id") val tenantId: Int? = null,
    val name: String,
    val kind: String,
    val text: String? = null,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "file_size") val fileSize: Int? = null,
    @ColumnInfo(name = "expiry_date") val expiryDate: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "email_logs")
data class EmailLogEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "realm_id") val realmId: Int,
    @ColumnInfo(name = "tenant_id") val tenantId: Int? = null,
    @ColumnInfo(name = "template_id") val templateId: Int? = null,
    @ColumnInfo(name = "document_id") val documentId: Int? = null,
    @ColumnInfo(name = "to_email") val toEmail: String,
    val subject: String,
    val body: String? = null,
    val kind: String,
    val status: String,
    val error: String? = null,
    @ColumnInfo(name = "sent_at") val sentAt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(tableName = "notification_log")
data class NotificationLogEntity(
    @PrimaryKey @ColumnInfo(name = "alert_key") val alertKey: String,
    val kind: String,
    val title: String,
    val body: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface TemplateDao {
    @Query("SELECT * FROM templates ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM templates ORDER BY name COLLATE NOCASE ASC")
    suspend fun all(): List<TemplateEntity>

    @Upsert
    suspend fun upsertAll(items: List<TemplateEntity>)

    @Query("DELETE FROM templates WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)

    @Query("DELETE FROM templates")
    suspend fun clear()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY id DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY id DESC")
    suspend fun all(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun byId(id: Int): DocumentEntity?

    @Upsert
    suspend fun upsert(entity: DocumentEntity)

    @Upsert
    suspend fun upsertAll(items: List<DocumentEntity>)

    @Query("DELETE FROM documents WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)

    @Query("DELETE FROM documents")
    suspend fun clear()
}

@Dao
interface EmailLogDao {
    @Query("SELECT * FROM email_logs ORDER BY COALESCE(sent_at, created_at) DESC, id DESC")
    fun observeAll(): Flow<List<EmailLogEntity>>

    @Query("SELECT * FROM email_logs ORDER BY COALESCE(sent_at, created_at) DESC, id DESC")
    suspend fun all(): List<EmailLogEntity>

    @Upsert
    suspend fun upsert(item: EmailLogEntity)

    @Upsert
    suspend fun upsertAll(items: List<EmailLogEntity>)

    @Query("DELETE FROM email_logs")
    suspend fun clear()
}

@Dao
interface NotificationLogDao {
    @Query("SELECT EXISTS(SELECT 1 FROM notification_log WHERE alert_key = :key)")
    suspend fun exists(key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: NotificationLogEntity)

    @Query("DELETE FROM notification_log")
    suspend fun clear()
}
