package com.deptos.android.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.SessionTokens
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
        val before = tokens.sessionId
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-02T10:00:00Z")
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-02T10:00:00Z")
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-02T10:00:00Z")

        store.clearLocalData()

        assertTrue(tokens.sessionId > before)
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))
        assertTrue(database.propertyDao().all().isEmpty())
        assertTrue(database.leaseDao().all().isEmpty())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertTrue(database.tenantDao().all().isEmpty())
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
            .addMigrations(DatabaseMigrations.MIGRATION_1_2, DatabaseMigrations.MIGRATION_2_3)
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
}
