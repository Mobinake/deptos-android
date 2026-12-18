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

@Entity(
    tableName = "rents",
    indices = [
        Index("tenant_id"),
        Index("term"),
        Index(value = ["year", "month"]),
    ],
)
data class RentEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "tenant_id") val tenantId: Int,
    @ColumnInfo(name = "tenant_name") val tenantName: String,
    val term: Long,
    val year: Int,
    val month: Int,
    @ColumnInfo(name = "period_start") val periodStart: String,
    @ColumnInfo(name = "period_end") val periodEnd: String,
    @ColumnInfo(name = "due_date") val dueDate: String,
    @ColumnInfo(name = "pre_tax_amount") val preTaxAmount: String,
    val charges: String,
    val debts: String,
    val discount: String,
    val vat: String,
    val balance: String,
    @ColumnInfo(name = "grand_total") val grandTotal: String,
    val payment: String,
    val remaining: String,
    val status: String,
    @ColumnInfo(name = "detail_loaded") val detailLoaded: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: String = "",
)

@Entity(
    tableName = "rent_line_items",
    foreignKeys = [
        ForeignKey(
            entity = RentEntity::class,
            parentColumns = ["id"],
            childColumns = ["rent_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("rent_id")],
)
data class RentLineItemEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "rent_id") val rentId: Int,
    val kind: String,
    val source: String,
    val description: String,
    val amount: String,
    @ColumnInfo(name = "property_id") val propertyId: Int? = null,
    @ColumnInfo(name = "created_at") val createdAt: String = "",
)

@Entity(
    tableName = "rent_payments",
    foreignKeys = [
        ForeignKey(
            entity = RentEntity::class,
            parentColumns = ["id"],
            childColumns = ["rent_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("rent_id")],
)
data class RentPaymentEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "rent_id") val rentId: Int,
    val date: String,
    val amount: String,
    @ColumnInfo(name = "payment_type") val paymentType: String,
    val reference: String? = null,
    @ColumnInfo(name = "payment_method") val paymentMethod: String? = null,
    @ColumnInfo(name = "payment_method_label") val paymentMethodLabel: String? = null,
    @ColumnInfo(name = "receipt_series_id") val receiptSeriesId: Int? = null,
    @ColumnInfo(name = "receipt_number") val receiptNumber: Int? = null,
    @ColumnInfo(name = "receipt_prefix") val receiptPrefix: String? = null,
    @ColumnInfo(name = "receipt_label") val receiptLabel: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String = "",
    @ColumnInfo(name = "updated_at") val updatedAt: String = "",
)

data class RentWithDetails(
    @Embedded val rent: RentEntity,
    @Relation(parentColumn = "id", entityColumn = "rent_id")
    val lineItems: List<RentLineItemEntity>,
    @Relation(parentColumn = "id", entityColumn = "rent_id")
    val payments: List<RentPaymentEntity>,
)

@Dao
interface RentDao {
    @Query(
        """
        SELECT * FROM rents
        WHERE year = :year AND month = :month
          AND (:status IS NULL OR status = :status)
        ORDER BY term ASC, tenant_name COLLATE NOCASE ASC, id ASC
        """,
    )
    fun observeMonth(year: Int, month: Int, status: String?): Flow<List<RentEntity>>

    @Query("SELECT * FROM rents WHERE tenant_id = :tenantId ORDER BY term ASC")
    fun observeTenantRents(tenantId: Int): Flow<List<RentEntity>>

    @Transaction
    @Query("SELECT * FROM rents WHERE tenant_id = :tenantId AND term = :term LIMIT 1")
    fun observeDetail(tenantId: Int, term: Long): Flow<RentWithDetails?>

    @Transaction
    @Query("SELECT * FROM rents WHERE tenant_id = :tenantId AND term = :term LIMIT 1")
    suspend fun detailByTenantAndTerm(tenantId: Int, term: Long): RentWithDetails?

    @Query("SELECT * FROM rents WHERE id = :id")
    suspend fun byId(id: Int): RentEntity?

    @Query("SELECT * FROM rents WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Int>): List<RentEntity>

    @Query("SELECT * FROM rents WHERE tenant_id = :tenantId AND term = :term LIMIT 1")
    suspend fun byTenantAndTerm(tenantId: Int, term: Long): RentEntity?

    @Query("SELECT * FROM rents ORDER BY term ASC, id ASC")
    suspend fun all(): List<RentEntity>

    @Query("SELECT * FROM rent_line_items WHERE rent_id = :rentId ORDER BY id ASC")
    suspend fun lineItemsFor(rentId: Int): List<RentLineItemEntity>

    @Query("SELECT * FROM rent_payments WHERE rent_id = :rentId ORDER BY date ASC, id ASC")
    suspend fun paymentsFor(rentId: Int): List<RentPaymentEntity>

    @Upsert
    suspend fun upsertRent(entity: RentEntity)

    @Upsert
    suspend fun upsertRents(entities: List<RentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItems(items: List<RentLineItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayments(payments: List<RentPaymentEntity>)

    @Query("DELETE FROM rent_line_items WHERE rent_id = :rentId")
    suspend fun deleteLineItemsFor(rentId: Int)

    @Query("DELETE FROM rent_payments WHERE rent_id = :rentId")
    suspend fun deletePaymentsFor(rentId: Int)

    @Query("DELETE FROM rents WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("DELETE FROM rents WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)

    @Query(
        """
        DELETE FROM rents
        WHERE year = :year AND month = :month
          AND (:status IS NULL OR status = :status)
        """,
    )
    suspend fun deleteMonth(year: Int, month: Int, status: String?)

    @Query(
        """
        DELETE FROM rents
        WHERE year = :year AND month = :month
          AND (:status IS NULL OR status = :status)
          AND id NOT IN (:keepIds)
        """,
    )
    suspend fun deleteMonthExcept(year: Int, month: Int, status: String?, keepIds: List<Int>)

    @Query("DELETE FROM rents WHERE tenant_id = :tenantId")
    suspend fun deleteForTenant(tenantId: Int)

    @Query("DELETE FROM rents WHERE tenant_id = :tenantId AND id NOT IN (:keepIds)")
    suspend fun deleteForTenantExcept(tenantId: Int, keepIds: List<Int>)

    @Query("DELETE FROM rents WHERE tenant_id = :tenantId AND period_start > :terminationDate")
    suspend fun deleteFutureRentsForTenant(tenantId: Int, terminationDate: String)

    @Query(
        """
        UPDATE rents
        SET period_end = :terminationDate,
            detail_loaded = 0
        WHERE tenant_id = :tenantId
          AND period_start <= :terminationDate
          AND period_end > :terminationDate
        """,
    )
    suspend fun clampEndedRentsForTenant(tenantId: Int, terminationDate: String)

    @Query("UPDATE rents SET detail_loaded = 0 WHERE tenant_id = :tenantId")
    suspend fun invalidateDetailsForTenant(tenantId: Int)

    @Query("DELETE FROM rents")
    suspend fun clear()

    @Transaction
    suspend fun replaceDetail(
        rent: RentEntity,
        lineItems: List<RentLineItemEntity>,
        payments: List<RentPaymentEntity>,
    ) {
        upsertRent(rent)
        deleteLineItemsFor(rent.id)
        if (lineItems.isNotEmpty()) insertLineItems(lineItems)
        deletePaymentsFor(rent.id)
        if (payments.isNotEmpty()) insertPayments(payments)
    }
}
