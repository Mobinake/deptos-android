package com.deptos.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tenants")
data class TenantEntity(
    @PrimaryKey @ColumnInfo(name = "local_id") val localId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    val reference: String? = null,
    @ColumnInfo(name = "lease_id") val leaseId: Int,
    val name: String,
    @ColumnInfo(name = "is_company") val isCompany: Boolean = false,
    val company: String? = null,
    val manager: String? = null,
    @ColumnInfo(name = "legal_form") val legalForm: String? = null,
    @ColumnInfo(name = "tax_id") val taxId: String? = null,
    val capital: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    @ColumnInfo(name = "zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    @ColumnInfo(name = "begin_date") val beginDate: String,
    @ColumnInfo(name = "end_date") val endDate: String,
    @ColumnInfo(name = "termination_date") val terminationDate: String? = null,
    @ColumnInfo(name = "is_vat") val isVat: Boolean = false,
    @ColumnInfo(name = "vat_ratio") val vatRatio: String = "0",
    val discount: String = "0",
    @ColumnInfo(name = "expected_security_deposit") val expectedSecurityDeposit: String? = null,
    @ColumnInfo(name = "renewal_count") val renewalCount: Int = 0,
    @ColumnInfo(name = "last_renewed_at") val lastRenewedAt: String? = null,
    val status: String = "active",
    @ColumnInfo(name = "deposit_balance") val depositBalance: String = "0",
    @ColumnInfo(name = "sync_status") val syncStatus: String = "SYNCED",
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(
    tableName = "tenant_contacts",
    foreignKeys = [
        ForeignKey(
            entity = TenantEntity::class,
            parentColumns = ["local_id"],
            childColumns = ["tenant_local_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tenant_local_id")],
)
data class TenantContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tenant_local_id") val tenantLocalId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    val name: String,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

@Entity(
    tableName = "tenant_properties",
    foreignKeys = [
        ForeignKey(
            entity = TenantEntity::class,
            parentColumns = ["local_id"],
            childColumns = ["tenant_local_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tenant_local_id")],
)
data class TenantPropertyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tenant_local_id") val tenantLocalId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    @ColumnInfo(name = "property_id") val propertyId: Int,
    val rent: String,
    @ColumnInfo(name = "expenses_json") val expensesJson: String = "[]",
    @ColumnInfo(name = "entry_date") val entryDate: String? = null,
    @ColumnInfo(name = "exit_date") val exitDate: String? = null,
)

@Entity(
    tableName = "security_deposits",
    foreignKeys = [
        ForeignKey(
            entity = TenantEntity::class,
            parentColumns = ["local_id"],
            childColumns = ["tenant_local_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tenant_local_id")],
)
data class SecurityDepositEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tenant_local_id") val tenantLocalId: String,
    @ColumnInfo(name = "server_id") val serverId: Int? = null,
    val kind: String,
    val amount: String,
    val date: String,
    @ColumnInfo(name = "payment_type") val paymentType: String,
    val reference: String? = null,
    @ColumnInfo(name = "payment_method") val paymentMethod: String? = null,
    @ColumnInfo(name = "payment_method_label") val paymentMethodLabel: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: String = "",
)

data class TenantWithChildren(
    @Embedded val tenant: TenantEntity,
    @Relation(parentColumn = "local_id", entityColumn = "tenant_local_id")
    val contacts: List<TenantContactEntity>,
    @Relation(parentColumn = "local_id", entityColumn = "tenant_local_id")
    val properties: List<TenantPropertyEntity>,
    @Relation(parentColumn = "local_id", entityColumn = "tenant_local_id")
    val deposits: List<SecurityDepositEntity>,
)

@Dao
interface TenantDao {
    @Transaction
    @Query(
        """
        SELECT * FROM tenants
        WHERE (:query = ''
            OR name LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(reference, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(company, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR IFNULL(city, '') LIKE '%' || :query || '%' COLLATE NOCASE)
          AND (:status IS NULL OR status = :status)
        ORDER BY name COLLATE NOCASE ASC
        """,
    )
    fun observeFiltered(query: String, status: String?): Flow<List<TenantWithChildren>>

    @Transaction
    @Query("SELECT * FROM tenants WHERE local_id = :localId")
    fun observeFull(localId: String): Flow<TenantWithChildren?>

    @Transaction
    @Query("SELECT * FROM tenants WHERE local_id = :localId")
    suspend fun fullByLocalId(localId: String): TenantWithChildren?

    @Query("SELECT * FROM tenants WHERE local_id = :localId")
    fun observeByLocalId(localId: String): Flow<TenantEntity?>

    @Query("SELECT * FROM tenants WHERE local_id = :localId")
    suspend fun byLocalId(localId: String): TenantEntity?

    @Query("SELECT * FROM tenants WHERE server_id = :serverId")
    suspend fun byServerId(serverId: Int): TenantEntity?

    @Query("SELECT * FROM tenants ORDER BY name COLLATE NOCASE ASC")
    suspend fun all(): List<TenantEntity>

    @Query(
        """
        SELECT * FROM tenants
        WHERE name LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(reference, '') LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(company, '') LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(city, '') LIKE '%' || :query || '%' COLLATE NOCASE
           OR IFNULL(tax_id, '') LIKE '%' || :query || '%' COLLATE NOCASE
        ORDER BY name COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    fun search(query: String, limit: Int): Flow<List<TenantEntity>>

    @Transaction
    @Query(
        """
        SELECT * FROM tenants
        WHERE status = 'active'
          AND termination_date IS NULL
          AND end_date >= :fromDate
          AND end_date <= :toDate
        ORDER BY end_date ASC, name COLLATE NOCASE ASC
        """,
    )
    fun observeNearRenewal(fromDate: String, toDate: String): Flow<List<TenantWithChildren>>

    @Upsert
    suspend fun upsert(entity: TenantEntity)

    @Query("DELETE FROM tenants WHERE local_id = :localId")
    suspend fun deleteByLocalId(localId: String)

    @Query("DELETE FROM tenants")
    suspend fun clear()

    @Query("SELECT * FROM tenant_contacts WHERE tenant_local_id = :tenantLocalId ORDER BY id ASC")
    suspend fun contactsFor(tenantLocalId: String): List<TenantContactEntity>

    @Query("SELECT * FROM tenant_properties WHERE tenant_local_id = :tenantLocalId ORDER BY id ASC")
    suspend fun propertiesFor(tenantLocalId: String): List<TenantPropertyEntity>

    @Query(
        """
        SELECT DISTINCT tp.property_id
        FROM tenant_properties tp
        INNER JOIN tenants t ON t.local_id = tp.tenant_local_id
        WHERE t.termination_date IS NULL
          AND t.status = 'active'
          AND tp.property_id IN (:propertyIds)
        """,
    )
    suspend fun activeOccupiedPropertyIds(propertyIds: List<Int>): List<Int>

    @Query("SELECT * FROM security_deposits WHERE tenant_local_id = :tenantLocalId ORDER BY id ASC")
    suspend fun depositsFor(tenantLocalId: String): List<SecurityDepositEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContacts(rows: List<TenantContactEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProperties(rows: List<TenantPropertyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeposit(row: SecurityDepositEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeposits(rows: List<SecurityDepositEntity>)

    @Query("DELETE FROM tenant_contacts WHERE tenant_local_id = :tenantLocalId")
    suspend fun deleteContactsFor(tenantLocalId: String)

    @Query("DELETE FROM tenant_properties WHERE tenant_local_id = :tenantLocalId")
    suspend fun deletePropertiesFor(tenantLocalId: String)

    @Query("DELETE FROM security_deposits WHERE tenant_local_id = :tenantLocalId")
    suspend fun deleteDepositsFor(tenantLocalId: String)

    @Transaction
    suspend fun replaceWithChildren(
        entity: TenantEntity,
        contacts: List<TenantContactEntity>,
        properties: List<TenantPropertyEntity>,
        deposits: List<SecurityDepositEntity>,
    ) {
        upsert(entity)
        deleteContactsFor(entity.localId)
        insertContacts(contacts)
        deletePropertiesFor(entity.localId)
        insertProperties(properties)
        deleteDepositsFor(entity.localId)
        insertDeposits(deposits)
    }

    @Transaction
    suspend fun replaceEditableChildren(
        entity: TenantEntity,
        contacts: List<TenantContactEntity>,
        properties: List<TenantPropertyEntity>,
    ) {
        upsert(entity)
        deleteContactsFor(entity.localId)
        insertContacts(contacts)
        deletePropertiesFor(entity.localId)
        insertProperties(properties)
    }
}
