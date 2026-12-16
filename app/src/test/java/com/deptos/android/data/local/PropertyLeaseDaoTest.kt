package com.deptos.android.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.testing.MemorySyncStateStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PropertyLeaseDaoTest {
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

    private fun property(
        localId: String,
        name: String,
        type: String = "apartment",
        city: String? = "Asunción",
        syncStatus: String = "SYNCED",
        serverId: Int? = null,
    ) = PropertyEntity(
        localId = localId,
        serverId = serverId,
        name = name,
        type = type,
        city = city,
        surface = "55.50",
        price = "1500000.00",
        status = "vacant",
        syncStatus = syncStatus,
        createdAt = "2026-12-01T10:00:00Z",
        updatedAt = "2026-12-01T10:00:00Z",
    )

    private fun lease(
        localId: String,
        name: String,
        active: Boolean = true,
        serverId: Int? = null,
    ) = LeaseEntity(
        localId = localId,
        serverId = serverId,
        name = name,
        numberOfTerms = 12,
        timeRange = "months",
        active = active,
        autoRenew = false,
        syncStatus = "SYNCED",
        createdAt = "2026-12-01T10:00:00Z",
        updatedAt = "2026-12-01T10:00:00Z",
    )

    @Test
    fun `observa propiedades filtrando por texto y tipo`() = runTest {
        database.propertyDao().upsert(property("p1", "Depto Centro", "apartment"))
        database.propertyDao().upsert(property("p2", "Oficina Norte", "office", city = "Luque"))
        database.propertyDao().upsert(property("p3", "Cochera Centro", "garage"))

        val all = database.propertyDao().observeFiltered("", null).first()
        assertEquals(3, all.size)

        val centro = database.propertyDao().observeFiltered("centro", null).first()
        assertEquals(setOf("p1", "p3"), centro.map { it.localId }.toSet())

        val oficinas = database.propertyDao().observeFiltered("", "office").first()
        assertEquals(listOf("p2"), oficinas.map { it.localId })

        val combinado = database.propertyDao().observeFiltered("centro", "garage").first()
        assertEquals(listOf("p3"), combinado.map { it.localId })
    }

    @Test
    fun `actualiza sync_status y busca por server_id`() = runTest {
        val store = RoomSessionLocalStore(database, syncState = MemorySyncStateStorage())
        assertTrue(database.propertyDao().all().isEmpty())

        database.propertyDao().upsert(
            property("p1", "Depto", syncStatus = "PENDING_CREATE"),
        )
        assertEquals("PENDING_CREATE", database.propertyDao().byLocalId("p1")?.syncStatus)

        database.propertyDao().upsert(
            property("p1", "Depto", syncStatus = "SYNCED", serverId = 42),
        )
        assertEquals(42, database.propertyDao().byServerId(42)?.serverId)
        assertEquals("SYNCED", database.propertyDao().byLocalId("p1")?.syncStatus)

        database.propertyDao().deleteByLocalId("p1")
        assertNull(database.propertyDao().byLocalId("p1"))
        store.clearLocalData()
    }

    @Test
    fun `observa plantillas de contrato filtrando activas`() = runTest {
        database.leaseDao().upsert(lease("l1", "Mensual", active = true))
        database.leaseDao().upsert(lease("l2", "Anual", active = false))

        val all = database.leaseDao().observeFiltered(null).first()
        assertEquals(2, all.size)

        val active = database.leaseDao().observeFiltered(true).first()
        assertEquals(listOf("l1"), active.map { it.localId })

        val inactive = database.leaseDao().observeFiltered(false).first()
        assertEquals(listOf("l2"), inactive.map { it.localId })

        database.leaseDao().upsert(lease("l1", "Mensual", active = false, serverId = 7))
        assertEquals(7, database.leaseDao().byServerId(7)?.serverId)
        assertEquals(2, database.leaseDao().observeFiltered(false).first().size)
    }

    @Test
    fun `cola de operaciones pendientes es FIFO y se actualiza`() = runTest {
        val dao = database.pendingSyncOpDao()
        val first = PendingSyncOpEntity(
            localId = "p1",
            entityType = "PROPERTY",
            operation = "CREATE",
            payloadJson = "{}",
            idempotencyKey = "key-1",
            createdAt = 1L,
        )
        val second = PendingSyncOpEntity(
            localId = "l1",
            entityType = "LEASE",
            operation = "UPDATE",
            payloadJson = "{}",
            idempotencyKey = "key-2",
            createdAt = 2L,
        )
        val firstId = dao.insert(first)
        dao.insert(second)

        val queued = dao.allFifo()
        assertEquals(listOf("CREATE", "UPDATE"), queued.map { it.operation })

        val updated = queued.first().copy(retryCount = 2, lastError = "timeout")
        dao.update(updated)
        assertEquals(2, dao.latestForLocal("p1")?.retryCount)
        assertEquals("timeout", dao.latestForLocal("p1")?.lastError)

        dao.deleteById(firstId)
        assertEquals(listOf("UPDATE"), dao.allFifo().map { it.operation })

        dao.deleteForLocal("l1")
        assertTrue(dao.allFifo().isEmpty())
    }

    @Test
    fun `actualizaciones y borrado condicionales respetan el payload vigente`() = runTest {
        val dao = database.pendingSyncOpDao()
        val id = dao.insert(
            PendingSyncOpEntity(
                localId = "t1",
                entityType = "TENANT",
                operation = "UPDATE",
                payloadJson = """{"name":"Viejo"}""",
                idempotencyKey = "key-1",
                createdAt = 1L,
            ),
        )

        assertEquals(0, dao.deleteIfPayloadMatches(id, """{"name":"Nuevo"}"""))
        assertEquals(0, dao.updateFailureIfPayloadMatches(id, """{"name":"Nuevo"}""", 1, "err"))
        assertEquals(0, dao.updateErrorIfPayloadMatches(id, """{"name":"Nuevo"}""", "err"))
        assertEquals(0, dao.latestForLocal("t1")?.retryCount)
        assertNull(dao.latestForLocal("t1")?.lastError)

        assertEquals(1, dao.updateFailureIfPayloadMatches(id, """{"name":"Viejo"}""", 2, "timeout"))
        assertEquals(2, dao.latestForLocal("t1")?.retryCount)
        assertEquals("timeout", dao.latestForLocal("t1")?.lastError)

        assertEquals(1, dao.updateErrorIfPayloadMatches(id, """{"name":"Viejo"}""", "conflicto"))
        assertEquals("conflicto", dao.latestForLocal("t1")?.lastError)

        dao.updateOperation(id, "CREATE")
        assertEquals("CREATE", dao.latestForLocal("t1")?.operation)

        assertEquals(1, dao.deleteIfPayloadMatches(id, """{"name":"Viejo"}"""))
        assertTrue(dao.allFifo().isEmpty())
    }
}
