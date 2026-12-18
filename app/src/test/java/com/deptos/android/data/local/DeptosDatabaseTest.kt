package com.deptos.android.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.di.DatabaseModule
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.TestData
import com.deptos.android.testing.ownerUser
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeptosDatabaseTest {
    private lateinit var database: DeptosDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `cachea la organizacion y la limpia`() = runTest {
        val entity = RealmEntity(
            id = 10,
            name = TestData.realmName,
            currency = "PYG",
            payloadJson = """{"id":10,"name":"${TestData.realmName}"}""",
            updatedAt = 1L,
        )

        database.realmDao().upsert(entity)

        assertEquals(TestData.realmName, database.realmDao().observe().first()?.name)
        assertEquals("PYG", database.realmDao().byId(10)?.currency)

        database.realmDao().upsert(entity.copy(name = "Renombrada", updatedAt = 2L))
        assertEquals(1, database.realmDao().all().size)
        assertEquals("Renombrada", database.realmDao().byId(10)?.name)

        database.realmDao().clear()
        assertNull(database.realmDao().observe().first())
    }

    @Test
    fun `guarda la sesion local con rol y realm`() = runTest {
        val user = ownerUser(id = 1, realmId = 10)

        database.userSessionDao().upsert(
            UserSessionEntity(
                id = user.id,
                email = user.email,
                firstname = user.firstname,
                lastname = user.lastname,
                realmId = user.realmId,
                role = user.role.wire,
                cachedAt = 1L,
            ),
        )

        val stored = database.userSessionDao().get()
        assertEquals(user.email, stored?.email)
        assertEquals(RealmRole.OWNER.wire, stored?.role)
        assertEquals(10, stored?.realmId)

        database.userSessionDao().clear()
        assertNull(database.userSessionDao().get())
    }

    @Test
    fun `RoomSessionLocalStore cachea y borra los datos locales`() = runTest {
        val store = RoomSessionLocalStore(database, syncState = MemorySyncStateStorage())
        val user = ownerUser(id = 1, realmId = 10)
        val realm = RealmEntity(
            id = 10,
            name = TestData.realmName,
            currency = "PYG",
            payloadJson = """{"id":10}""",
            updatedAt = 1L,
        )

        store.cacheUser(user)
        database.realmDao().upsert(realm)
        assertEquals(user.email, database.userSessionDao().get()?.email)
        assertEquals(TestData.realmName, database.realmDao().byId(10)?.name)

        store.clearLocalData()
        assertNull(database.userSessionDao().get())
        assertNull(database.realmDao().byId(10))
        assertNull(database.realmDao().observe().first())
    }

    @Test
    fun `clearLocalData limpia tablas de trabajo y avanza la generacion de sesion`() = runTest {
        val tokens = SessionTokens()
        val syncState = MemorySyncStateStorage()
        val store = RoomSessionLocalStore(database, tokens, syncState)
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "p1",
                name = "Depto",
                type = "apartment",
                status = "vacant",
                syncStatus = "PENDING_CREATE",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "l1",
                name = "Mensual",
                numberOfTerms = 12,
                timeRange = "months",
                syncStatus = "SYNCED",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.pendingSyncOpDao().insert(
            PendingSyncOpEntity(
                localId = "p1",
                entityType = "PROPERTY",
                operation = "CREATE",
                payloadJson = "{}",
                idempotencyKey = "key-1",
                createdAt = 1L,
            ),
        )
        database.tenantDao().upsert(
            TenantEntity(
                localId = "t1",
                leaseId = 3,
                name = "Inquilino",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.rentDao().upsertRent(
            RentEntity(
                id = 99,
                tenantId = 21,
                tenantName = "Inquilino",
                term = 2026120100L,
                year = 2026,
                month = 12,
                periodStart = "2026-12-01",
                periodEnd = "2026-12-31",
                dueDate = "2026-12-05",
                preTaxAmount = "1500000.00",
                charges = "0.00",
                debts = "0.00",
                discount = "0.00",
                vat = "0.00",
                balance = "0.00",
                grandTotal = "1500000.00",
                payment = "0.00",
                remaining = "1500000.00",
                status = "unpaid",
            ),
        )
        database.dashboardDao().upsertSummary(
            DashboardSummaryEntity(year = 2026, month = 12, payloadJson = "{}", updatedAt = 1L),
        )
        database.dashboardDao().upsertTodos(DashboardTodosEntity(payloadJson = "{}", updatedAt = 1L))
        database.dashboardDao().upsertActivity(
            DashboardActivityEntity(year = 2026, payloadJson = "{}", updatedAt = 1L),
        )
        val before = tokens.sessionId
        val generation = syncState.generation()
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-02T10:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-02T10:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-02T10:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.RENT, "2026-12-02T10:00:00Z", generation)

        store.clearLocalData()

        assertTrue(tokens.sessionId > before)
        assertTrue(syncState.generation() > generation)
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))
        assertNull(syncState.lastSyncAt(SyncEntityType.RENT))
        assertTrue(database.propertyDao().all().isEmpty())
        assertTrue(database.leaseDao().all().isEmpty())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertTrue(database.tenantDao().all().isEmpty())
        assertTrue(database.rentDao().all().isEmpty())
        assertNull(database.dashboardDao().summary())
        assertNull(database.dashboardDao().todos())
        assertNull(database.dashboardDao().activity(2026))
    }

    @Test
    fun `migracion 2 a 3 conserva datos previos y crea tablas de inquilinos con cascade`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-2-3-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL)",
        )
        legacy.execSQL("INSERT INTO realms VALUES (10, 'Org Legacy', 'PYG', '{}', 1)")
        legacy.execSQL(
            "INSERT INTO properties VALUES ('p-legacy', 7, 'Depto Legacy', 'apartment', NULL, NULL, NULL, NULL, " +
                "NULL, NULL, NULL, 'Asunción', NULL, NULL, '100.00', 'vacant', 'SYNCED', '2026-12-01T10:00:00Z', " +
                "'2026-12-01T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO leases VALUES ('l-legacy', 3, 'Mensual', NULL, 12, 'months', 1, 0, 'SYNCED', " +
                "'2026-12-01T10:00:00Z', '2026-12-01T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO pending_sync_ops (local_id, entity_type, operation, payload_json, idempotency_key, " +
                "retry_count, last_error, created_at) VALUES ('p-legacy', 'PROPERTY', 'UPDATE', '{}', 'key-1', 0, NULL, 5)",
        )
        legacy.version = 2
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_1_2,
                DatabaseMigrations.MIGRATION_2_3,
                DatabaseMigrations.MIGRATION_3_4,
                DatabaseMigrations.MIGRATION_4_5,
                DatabaseMigrations.MIGRATION_5_6,
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Org Legacy", migrated.realmDao().byId(10)?.name)
            assertEquals("Depto Legacy", migrated.propertyDao().byLocalId("p-legacy")?.name)
            assertEquals(7, migrated.propertyDao().byServerId(7)?.serverId)
            assertEquals("Mensual", migrated.leaseDao().byLocalId("l-legacy")?.name)
            assertEquals(1, migrated.pendingSyncOpDao().allFifo().size)
            assertTrue(migrated.tenantDao().all().isEmpty())

            migrated.tenantDao().replaceWithChildren(
                entity = TenantEntity(
                    localId = "t-local",
                    serverId = 21,
                    leaseId = 3,
                    name = "Inquilino Migrado",
                    beginDate = "2026-01-01",
                    endDate = "2026-12-31",
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
                contacts = listOf(
                    TenantContactEntity(tenantLocalId = "t-local", name = "Contacto"),
                ),
                properties = listOf(
                    TenantPropertyEntity(tenantLocalId = "t-local", propertyId = 7, rent = "1500000.00"),
                ),
                deposits = listOf(
                    SecurityDepositEntity(
                        tenantLocalId = "t-local",
                        kind = "entry",
                        amount = "1500000.00",
                        date = "2026-01-05",
                        paymentType = "transfer",
                    ),
                ),
            )
            val stored = migrated.tenantDao().fullByLocalId("t-local")
            assertNotNull(stored)
            assertEquals("Inquilino Migrado", stored?.tenant?.name)
            assertEquals(1, stored?.contacts?.size)
            assertEquals(1, stored?.properties?.size)
            assertEquals(1, stored?.deposits?.size)

            migrated.tenantDao().deleteByLocalId("t-local")
            assertNull(migrated.tenantDao().byLocalId("t-local"))
            assertTrue(migrated.tenantDao().contactsFor("t-local").isEmpty())
            assertTrue(migrated.tenantDao().propertiesFor("t-local").isEmpty())
            assertTrue(migrated.tenantDao().depositsFor("t-local").isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `clearLocalData limpia los cursores antes de borrar las tablas locales`() = runTest {
        val tokens = SessionTokens()
        val inner = MemorySyncStateStorage()
        val generation = inner.generation()
        inner.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-02T10:00:00Z", generation)
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "p1",
                name = "Depto",
                type = "apartment",
                status = "vacant",
                syncStatus = "PENDING_CREATE",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        var rowsAtReset = -1
        var cursorAtReset: String? = "sin-leer"
        val ordered = object : SyncStateStorage by inner {
            override suspend fun resetForSession(): Long {
                rowsAtReset = database.propertyDao().all().size
                cursorAtReset = inner.lastSyncAt(SyncEntityType.PROPERTY)
                return inner.resetForSession()
            }
        }
        val store = RoomSessionLocalStore(database, tokens, ordered)

        store.clearLocalData()

        assertEquals(1, rowsAtReset)
        assertEquals("2026-12-02T10:00:00Z", cursorAtReset)
        assertNull(inner.lastSyncAt(SyncEntityType.PROPERTY))
        assertTrue(database.propertyDao().all().isEmpty())
    }

    @Test
    fun `markDispatched condicional solo reclama la op si el payload coincide`() = runTest {
        val id = database.pendingSyncOpDao().insert(
            PendingSyncOpEntity(
                localId = "p-1",
                entityType = "PROPERTY",
                operation = "CREATE",
                payloadJson = "{\"name\":\"Depto\"}",
                idempotencyKey = "key-1",
                createdAt = 5L,
            ),
        )

        assertEquals(0, database.pendingSyncOpDao().markDispatched(id, 10L, "{\"name\":\"Otro\"}"))
        assertNull(database.pendingSyncOpDao().allFifo().single().dispatchedAt)
        assertEquals(1, database.pendingSyncOpDao().markDispatched(id, 20L, "{\"name\":\"Depto\"}"))
        assertEquals(20L, database.pendingSyncOpDao().allFifo().single().dispatchedAt)
        assertEquals(1, database.pendingSyncOpDao().markDispatched(id, 30L, "{\"name\":\"Depto\"}"))
        database.pendingSyncOpDao().deleteById(id)
        assertEquals(0, database.pendingSyncOpDao().markDispatched(id, 40L, "{\"name\":\"Depto\"}"))
    }

    @Test
    fun `migracion 3 a 4 agrega dispatched_at y server_id conservando las operaciones`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-3-4-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "INSERT INTO pending_sync_ops (local_id, entity_type, operation, payload_json, idempotency_key, " +
                "retry_count, last_error, created_at) VALUES ('p-1', 'PROPERTY', 'CREATE', '{\"name\":\"Depto\"}', " +
                "'key-1', 2, 'fallo previo', 5)",
        )
        legacy.version = 3
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_3_4,
                DatabaseMigrations.MIGRATION_4_5,
                DatabaseMigrations.MIGRATION_5_6,
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val op = migrated.pendingSyncOpDao().allFifo().single()
            assertEquals("p-1", op.localId)
            assertEquals("CREATE", op.operation)
            assertEquals("{\"name\":\"Depto\"}", op.payloadJson)
            assertEquals(2, op.retryCount)
            assertEquals(5L, op.dispatchedAt)
            assertNull(op.serverId)

            migrated.pendingSyncOpDao().markDispatched(op.id, 77L)
            assertEquals(5L, migrated.pendingSyncOpDao().allFifo().single().dispatchedAt)
            assertEquals(1, migrated.pendingSyncOpDao().markDispatched(op.id, 99L, op.payloadJson))
            migrated.pendingSyncOpDao().assignServerId(op.id, 42, "{\"id\":42}")
            val updated = migrated.pendingSyncOpDao().allFifo().single()
            assertEquals(99L, updated.dispatchedAt)
            assertEquals(42, updated.serverId)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migracion 4 a 5 crea local_meta y conserva datos previos`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-4-5-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL, `dispatched_at` INTEGER, `server_id` INTEGER)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "INSERT INTO tenants (local_id, server_id, reference, lease_id, name, is_company, begin_date, " +
                "end_date, is_vat, vat_ratio, discount, renewal_count, status, deposit_balance, sync_status, " +
                "created_at, updated_at) VALUES ('t-local', 21, 'REF', 3, 'Inquilino Legacy', 0, '2026-01-01', " +
                "'2026-12-31', 0, '0', '0', 0, 'active', '0.00', 'SYNCED', '2026-12-01T10:00:00Z', " +
                "'2026-12-01T10:00:00Z')",
        )
        legacy.version = 4
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_4_5,
                DatabaseMigrations.MIGRATION_5_6,
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Inquilino Legacy", migrated.tenantDao().byLocalId("t-local")?.name)
            assertEquals(0L, migrated.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
            assertEquals(1L, migrated.localMetaDao().bump(LocalMetaKeys.TENANT_ONLINE_EPOCH))
            assertEquals(2L, migrated.localMetaDao().bump(LocalMetaKeys.TENANT_ONLINE_EPOCH))
            assertEquals(2L, migrated.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
            migrated.localMetaDao().clear()
            assertEquals(0L, migrated.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migracion 5 a 6 crea tablas de alquileres con cascade y conserva datos previos`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-5-6-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL, `dispatched_at` INTEGER, `server_id` INTEGER)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `local_meta` (`meta_key` TEXT NOT NULL, `meta_value` INTEGER NOT NULL, " +
                "PRIMARY KEY(`meta_key`))",
        )
        legacy.execSQL("INSERT INTO local_meta VALUES ('online_epoch_TENANT', 3)")
        legacy.version = 5
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_5_6,
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(3L, migrated.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
            migrated.rentDao().replaceDetail(
                rent = RentEntity(
                    id = 101,
                    tenantId = 21,
                    tenantName = "Inquilino Migrado",
                    term = 2026120100L,
                    year = 2026,
                    month = 12,
                    periodStart = "2026-12-01",
                    periodEnd = "2026-12-31",
                    dueDate = "2026-12-05",
                    preTaxAmount = "1500000.00",
                    charges = "100000.00",
                    debts = "0.00",
                    discount = "0.00",
                    vat = "0.00",
                    balance = "0.00",
                    grandTotal = "1600000.00",
                    payment = "500000.00",
                    remaining = "1100000.00",
                    status = "partially_paid",
                    detailLoaded = true,
                ),
                lineItems = listOf(
                    RentLineItemEntity(
                        id = 1,
                        rentId = 101,
                        kind = "pre_tax",
                        source = "contract",
                        description = "Depto",
                        amount = "1500000.00",
                    ),
                ),
                payments = listOf(
                    RentPaymentEntity(
                        id = 10,
                        rentId = 101,
                        date = "2026-12-02",
                        amount = "500000.00",
                        paymentType = "transfer",
                    ),
                ),
            )
            val stored = migrated.rentDao().detailByTenantAndTerm(21, 2026120100L)
            assertNotNull(stored)
            assertEquals(1, stored?.lineItems?.size)
            assertEquals(1, stored?.payments?.size)

            migrated.rentDao().deleteById(101)
            assertNull(migrated.rentDao().byId(101))
            assertTrue(migrated.rentDao().lineItemsFor(101).isEmpty())
            assertTrue(migrated.rentDao().paymentsFor(101).isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migracion 6 a 7 crea cache del dashboard y conserva datos previos`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-6-7-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL, `dispatched_at` INTEGER, `server_id` INTEGER)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `local_meta` (`meta_key` TEXT NOT NULL, `meta_value` INTEGER NOT NULL, " +
                "PRIMARY KEY(`meta_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rents` (`id` INTEGER NOT NULL, `tenant_id` INTEGER NOT NULL, " +
                "`tenant_name` TEXT NOT NULL, `term` INTEGER NOT NULL, `year` INTEGER NOT NULL, " +
                "`month` INTEGER NOT NULL, `period_start` TEXT NOT NULL, `period_end` TEXT NOT NULL, " +
                "`due_date` TEXT NOT NULL, `pre_tax_amount` TEXT NOT NULL, `charges` TEXT NOT NULL, " +
                "`debts` TEXT NOT NULL, `discount` TEXT NOT NULL, `vat` TEXT NOT NULL, " +
                "`balance` TEXT NOT NULL, `grand_total` TEXT NOT NULL, `payment` TEXT NOT NULL, " +
                "`remaining` TEXT NOT NULL, `status` TEXT NOT NULL, `detail_loaded` INTEGER NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_tenant_id` ON `rents` (`tenant_id`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_term` ON `rents` (`term`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_year_month` ON `rents` (`year`, `month`)")
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_line_items` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`kind` TEXT NOT NULL, `source` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`amount` TEXT NOT NULL, `property_id` INTEGER, `created_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_line_items_rent_id` ON `rent_line_items` (`rent_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_payments` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`date` TEXT NOT NULL, `amount` TEXT NOT NULL, `payment_type` TEXT NOT NULL, " +
                "`reference` TEXT, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_payments_rent_id` ON `rent_payments` (`rent_id`)",
        )
        legacy.execSQL("INSERT INTO realms VALUES (10, 'Org Legacy', 'PYG', '{}', 1)")
        legacy.execSQL(
            "INSERT INTO properties VALUES ('p-legacy', 7, 'Depto Legacy', 'apartment', NULL, NULL, NULL, NULL, " +
                "NULL, NULL, NULL, 'Asunción', NULL, NULL, '100.00', 'vacant', 'SYNCED', " +
                "'2026-12-01T10:00:00Z', '2026-12-01T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO rents VALUES (101, 21, 'Inquilino Legacy', 2026120100, 2026, 12, '2026-12-01', " +
                "'2026-12-31', '2026-12-05', '1500000.00', '0.00', '0.00', '0.00', '0.00', '0.00', " +
                "'1500000.00', '0.00', '1500000.00', 'unpaid', 0, '2026-12-01T10:00:00Z', " +
                "'2026-12-01T10:00:00Z')",
        )
        legacy.version = 6
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Org Legacy", migrated.realmDao().byId(10)?.name)
            assertEquals("Depto Legacy", migrated.propertyDao().byLocalId("p-legacy")?.name)
            assertEquals("Inquilino Legacy", migrated.rentDao().byId(101)?.tenantName)
            assertNull(migrated.dashboardDao().summary())
            assertNull(migrated.dashboardDao().todos())
            assertNull(migrated.dashboardDao().activity(2026))

            migrated.dashboardDao().upsertSummary(
                DashboardSummaryEntity(year = 2026, month = 12, payloadJson = """{"ok":true}""", updatedAt = 5L),
            )
            migrated.dashboardDao().upsertTodos(
                DashboardTodosEntity(payloadJson = """{"items":[]}""", updatedAt = 6L),
            )
            migrated.dashboardDao().upsertActivity(
                DashboardActivityEntity(year = 2026, payloadJson = """{"year":2026}""", updatedAt = 7L),
            )
            migrated.dashboardDao().upsertActivity(
                DashboardActivityEntity(year = 2025, payloadJson = """{"year":2025}""", updatedAt = 8L),
            )

            assertEquals(2026, migrated.dashboardDao().summary()?.year)
            assertEquals(12, migrated.dashboardDao().summary()?.month)
            assertEquals(5L, migrated.dashboardDao().summary()?.updatedAt)
            assertEquals(6L, migrated.dashboardDao().todos()?.updatedAt)
            assertEquals("""{"year":2026}""", migrated.dashboardDao().activity(2026)?.payloadJson)
            assertEquals("""{"year":2025}""", migrated.dashboardDao().activity(2025)?.payloadJson)

            migrated.dashboardDao().clearAll()
            assertNull(migrated.dashboardDao().summary())
            assertNull(migrated.dashboardDao().todos())
            assertNull(migrated.dashboardDao().activity(2026))
            assertNull(migrated.dashboardDao().activity(2025))
            // Los datos previos a la migración siguen intactos después de limpiar el cache.
            assertEquals("Org Legacy", migrated.realmDao().byId(10)?.name)
            assertEquals("Inquilino Legacy", migrated.rentDao().byId(101)?.tenantName)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migracion 7 a 8 crea tablas de plantillas documentos correos y notificaciones conservando datos`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val name = "migration-7-8-" + UUID.randomUUID().toString().take(8) + ".db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL, `dispatched_at` INTEGER, `server_id` INTEGER)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `local_meta` (`meta_key` TEXT NOT NULL, `meta_value` INTEGER NOT NULL, " +
                "PRIMARY KEY(`meta_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rents` (`id` INTEGER NOT NULL, `tenant_id` INTEGER NOT NULL, " +
                "`tenant_name` TEXT NOT NULL, `term` INTEGER NOT NULL, `year` INTEGER NOT NULL, " +
                "`month` INTEGER NOT NULL, `period_start` TEXT NOT NULL, `period_end` TEXT NOT NULL, " +
                "`due_date` TEXT NOT NULL, `pre_tax_amount` TEXT NOT NULL, `charges` TEXT NOT NULL, " +
                "`debts` TEXT NOT NULL, `discount` TEXT NOT NULL, `vat` TEXT NOT NULL, " +
                "`balance` TEXT NOT NULL, `grand_total` TEXT NOT NULL, `payment` TEXT NOT NULL, " +
                "`remaining` TEXT NOT NULL, `status` TEXT NOT NULL, `detail_loaded` INTEGER NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_tenant_id` ON `rents` (`tenant_id`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_term` ON `rents` (`term`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_year_month` ON `rents` (`year`, `month`)")
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_line_items` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`kind` TEXT NOT NULL, `source` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`amount` TEXT NOT NULL, `property_id` INTEGER, `created_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_line_items_rent_id` ON `rent_line_items` (`rent_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_payments` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`date` TEXT NOT NULL, `amount` TEXT NOT NULL, `payment_type` TEXT NOT NULL, " +
                "`reference` TEXT, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_payments_rent_id` ON `rent_payments` (`rent_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_summary_cache` (`cache_key` TEXT NOT NULL, " +
                "`year` INTEGER NOT NULL, `month` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, " +
                "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_todos_cache` (`cache_key` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_activity_cache` (`year` INTEGER NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`year`))",
        )
        legacy.execSQL("INSERT INTO realms VALUES (10, 'Org Legacy', 'PYG', '{}', 1)")
        legacy.execSQL(
            "INSERT INTO tenants VALUES ('t-legacy', 21, 'REF', 3, 'Inquilino Legacy', 0, NULL, NULL, NULL, NULL, " +
                "NULL, NULL, NULL, NULL, 'Asunción', NULL, NULL, '2026-01-01', '2026-12-31', NULL, 0, '0', '0', " +
                "NULL, 0, NULL, 'active', '0.00', 'SYNCED', '2026-12-01T10:00:00Z', '2026-12-01T10:00:00Z')",
        )
        legacy.version = 7
        legacy.close()

        val migrated = Room.databaseBuilder(context, DeptosDatabase::class.java, name)
            .addMigrations(
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Org Legacy", migrated.realmDao().byId(10)?.name)
            assertEquals("Inquilino Legacy", migrated.tenantDao().byLocalId("t-legacy")?.name)

            migrated.templateDao().upsertAll(
                listOf(
                    TemplateEntity(
                        id = 1,
                        realmId = 10,
                        name = "Contrato base",
                        kind = "text",
                        text = "Cuerpo",
                        createdAt = "2026-12-01T10:00:00Z",
                        updatedAt = "2026-12-01T10:00:00Z",
                    ),
                ),
            )
            assertEquals("Contrato base", migrated.templateDao().all().single().name)
            migrated.templateDao().deleteByIds(listOf(1))
            assertTrue(migrated.templateDao().all().isEmpty())

            migrated.documentDao().upsert(
                DocumentEntity(
                    id = 4,
                    realmId = 10,
                    tenantId = 21,
                    name = "Recibo.pdf",
                    kind = "file",
                    mimeType = "application/pdf",
                    fileSize = 13,
                    expiryDate = "2027-01-01",
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
            )
            assertEquals(21, migrated.documentDao().byId(4)?.tenantId)
            assertEquals("2027-01-01", migrated.documentDao().byId(4)?.expiryDate)
            migrated.documentDao().clear()

            migrated.emailLogDao().upsert(
                EmailLogEntity(
                    id = 8,
                    realmId = 10,
                    tenantId = 21,
                    toEmail = "ana@deptos.test",
                    subject = "Aviso",
                    kind = "rent_notice",
                    status = "sent",
                    sentAt = "2026-12-17T10:00:00Z",
                    createdAt = "2026-12-17T10:00:00Z",
                ),
            )
            assertEquals("Aviso", migrated.emailLogDao().all().single().subject)
            migrated.emailLogDao().clear()

            assertFalse(migrated.notificationLogDao().exists("contract-21"))
            migrated.notificationLogDao().insert(
                NotificationLogEntity(
                    alertKey = "contract-21",
                    kind = "contract",
                    title = "Contrato próximo a vencer",
                    body = "Ana vence mañana",
                    createdAt = 1L,
                ),
            )
            assertTrue(migrated.notificationLogDao().exists("contract-21"))
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `el builder de produccion migra una base v8 poblada y conserva las filas`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("deptos.db")
        val path = context.getDatabasePath("deptos.db")
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        createV8Schema(legacy)
        legacy.execSQL("INSERT INTO realms VALUES (10, 'Org Legacy', 'PYG', '{}', 1)")
        legacy.execSQL(
            "INSERT INTO tenants VALUES ('t-legacy', 21, 'REF', 3, 'Inquilino Legacy', 0, NULL, NULL, NULL, NULL, " +
                "NULL, NULL, NULL, NULL, 'Asunción', NULL, NULL, '2026-01-01', '2026-12-31', NULL, 0, '0', '0', " +
                "NULL, 0, NULL, 'active', '0.00', 'SYNCED', '2026-12-01T10:00:00Z', '2026-12-01T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO security_deposits (id, tenant_local_id, server_id, kind, amount, date, payment_type, " +
                "reference, created_at, updated_at) VALUES (7, 't-legacy', 3, 'entry', '1500000.00', " +
                "'2026-01-05', 'transfer', 'DEP-1', '2026-01-05T10:00:00Z', '2026-01-05T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO rents VALUES (101, 21, 'Inquilino Legacy', 2026120100, 2026, 12, '2026-12-01', " +
                "'2026-12-31', '2026-12-05', '1500000.00', '0.00', '0.00', '0.00', '0.00', '0.00', " +
                "'1500000.00', '0.00', '1500000.00', 'unpaid', 0, '2026-12-01T10:00:00Z', " +
                "'2026-12-01T10:00:00Z')",
        )
        legacy.execSQL(
            "INSERT INTO rent_payments VALUES (50, 101, '2026-12-03', '500000.00', 'transfer', 'TRX-1', " +
                "'2026-12-03T10:00:00Z', '2026-12-03T10:00:00Z')",
        )
        legacy.version = 8
        legacy.close()

        val migrated = DatabaseModule.provideDatabase(context)
        try {
            assertEquals("Org Legacy", migrated.realmDao().byId(10)?.name)
            assertEquals("Inquilino Legacy", migrated.tenantDao().byLocalId("t-legacy")?.name)
            val deposit = migrated.tenantDao().depositsFor("t-legacy").single()
            assertEquals("transfer", deposit.paymentType)
            assertNull(deposit.paymentMethod)
            val payment = migrated.rentDao().paymentsFor(101).single()
            assertEquals("transfer", payment.paymentType)
            assertEquals("TRX-1", payment.reference)
            assertNull(payment.paymentMethod)
            assertNull(payment.receiptLabel)
            val columns = mutableSetOf<String>()
            migrated.openHelper.readableDatabase.query("PRAGMA table_info(`rent_payments`)").use { cursor ->
                while (cursor.moveToNext()) columns += cursor.getString(1)
            }
            assertTrue(columns.containsAll(listOf("payment_method", "payment_method_label", "receipt_label")))
            val depositColumns = mutableSetOf<String>()
            migrated.openHelper.readableDatabase.query("PRAGMA table_info(`security_deposits`)").use { cursor ->
                while (cursor.moveToNext()) depositColumns += cursor.getString(1)
            }
            assertTrue(depositColumns.containsAll(listOf("payment_method", "payment_method_label")))
            val propertyColumns = mutableSetOf<String>()
            migrated.openHelper.readableDatabase.query("PRAGMA table_info(`properties`)").use { cursor ->
                while (cursor.moveToNext()) propertyColumns += cursor.getString(1)
            }
            assertTrue(propertyColumns.containsAll(listOf("parent_id", "floor")))
            assertEquals(10, migrated.openHelper.readableDatabase.version)
        } finally {
            migrated.close()
            context.deleteDatabase("deptos.db")
        }
    }

    @Test
    fun `migracion 9 a 10 agrega parent_id y floor en properties conservando filas`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("deptos.db")
        val path = context.getDatabasePath("deptos.db")
        path.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        createV8Schema(legacy)
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `payment_method` TEXT")
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `payment_method_label` TEXT")
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_series_id` INTEGER")
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_number` INTEGER")
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_prefix` TEXT")
        legacy.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_label` TEXT")
        legacy.execSQL("ALTER TABLE `security_deposits` ADD COLUMN `payment_method` TEXT")
        legacy.execSQL("ALTER TABLE `security_deposits` ADD COLUMN `payment_method_label` TEXT")
        legacy.execSQL(
            "INSERT INTO properties VALUES ('p-legacy', 10, 'Edificio Central', 'building', NULL, NULL, " +
                "NULL, NULL, 'Av. Mariscal', NULL, NULL, 'Asunción', NULL, 'Paraguay', NULL, 'vacant', " +
                "'SYNCED', '2026-12-01T10:00:00Z', '2026-12-01T10:00:00Z')",
        )
        legacy.version = 9
        legacy.close()

        val migrated = DatabaseModule.provideDatabase(context)
        try {
            val building = migrated.propertyDao().byLocalId("p-legacy")
            assertNotNull(building)
            assertNull(building?.parentId)
            assertNull(building?.floor)

            migrated.propertyDao().upsert(
                PropertyEntity(
                    localId = "p-unit",
                    serverId = 25,
                    name = "Depto 2B",
                    type = "apartment",
                    parentId = 10,
                    floor = "2",
                    createdAt = "2026-12-02T10:00:00Z",
                    updatedAt = "2026-12-02T10:00:00Z",
                ),
            )
            val unit = migrated.propertyDao().byLocalId("p-unit")
            assertEquals(10, unit?.parentId)
            assertEquals("2", unit?.floor)
        } finally {
            migrated.close()
            context.deleteDatabase("deptos.db")
        }
    }

    private fun createV8Schema(legacy: SQLiteDatabase) {
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `realms` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_session` (`id` INTEGER NOT NULL, `email` TEXT NOT NULL, " +
                "`firstname` TEXT NOT NULL, `lastname` TEXT NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `properties` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `price` TEXT, `status` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `leases` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`name` TEXT NOT NULL, `description` TEXT, `number_of_terms` INTEGER NOT NULL, " +
                "`time_range` TEXT NOT NULL, `active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`local_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                "`last_error` TEXT, `created_at` INTEGER NOT NULL, `dispatched_at` INTEGER, `server_id` INTEGER)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenants` (`local_id` TEXT NOT NULL, `server_id` INTEGER, " +
                "`reference` TEXT, `lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, " +
                "`phone1` TEXT, `phone2` TEXT, FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                "ON `tenant_contacts` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `tenant_properties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `property_id` INTEGER NOT NULL, " +
                "`rent` TEXT NOT NULL, `expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                "ON `tenant_properties` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `security_deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tenant_local_id` TEXT NOT NULL, `server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                "ON `security_deposits` (`tenant_local_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `local_meta` (`meta_key` TEXT NOT NULL, `meta_value` INTEGER NOT NULL, " +
                "PRIMARY KEY(`meta_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rents` (`id` INTEGER NOT NULL, `tenant_id` INTEGER NOT NULL, " +
                "`tenant_name` TEXT NOT NULL, `term` INTEGER NOT NULL, `year` INTEGER NOT NULL, " +
                "`month` INTEGER NOT NULL, `period_start` TEXT NOT NULL, `period_end` TEXT NOT NULL, " +
                "`due_date` TEXT NOT NULL, `pre_tax_amount` TEXT NOT NULL, `charges` TEXT NOT NULL, " +
                "`debts` TEXT NOT NULL, `discount` TEXT NOT NULL, `vat` TEXT NOT NULL, " +
                "`balance` TEXT NOT NULL, `grand_total` TEXT NOT NULL, `payment` TEXT NOT NULL, " +
                "`remaining` TEXT NOT NULL, `status` TEXT NOT NULL, `detail_loaded` INTEGER NOT NULL, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_tenant_id` ON `rents` (`tenant_id`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_term` ON `rents` (`term`)")
        legacy.execSQL("CREATE INDEX IF NOT EXISTS `index_rents_year_month` ON `rents` (`year`, `month`)")
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_line_items` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`kind` TEXT NOT NULL, `source` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`amount` TEXT NOT NULL, `property_id` INTEGER, `created_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_line_items_rent_id` ON `rent_line_items` (`rent_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `rent_payments` (`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                "`date` TEXT NOT NULL, `amount` TEXT NOT NULL, `payment_type` TEXT NOT NULL, " +
                "`reference` TEXT, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_rent_payments_rent_id` ON `rent_payments` (`rent_id`)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_summary_cache` (`cache_key` TEXT NOT NULL, " +
                "`year` INTEGER NOT NULL, `month` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, " +
                "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_todos_cache` (`cache_key` TEXT NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `dashboard_activity_cache` (`year` INTEGER NOT NULL, " +
                "`payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`year`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `templates` (`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL, `description` TEXT, `kind` TEXT NOT NULL, `text` TEXT, " +
                "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `documents` (`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`tenant_id` INTEGER, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `text` TEXT, " +
                "`mime_type` TEXT, `file_size` INTEGER, `expiry_date` TEXT, `created_at` TEXT NOT NULL, " +
                "`updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `email_logs` (`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, " +
                "`tenant_id` INTEGER, `template_id` INTEGER, `document_id` INTEGER, `to_email` TEXT NOT NULL, " +
                "`subject` TEXT NOT NULL, `body` TEXT, `kind` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`error` TEXT, `sent_at` TEXT, `created_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `notification_log` (`alert_key` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `body` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`alert_key`))",
        )
    }
}
