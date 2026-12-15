package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.testJson
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
class PropertyRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultPropertyRepository
    private val trigger = RecordingSyncTrigger()
    private val syncState = MemorySyncStateStorage()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultPropertyRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.propertyDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun propertyJson(
        id: Int = 11,
        name: String = "Depto Centro",
        type: String = "apartment",
        price: String = "1500000.00",
        surface: String = "55.50",
        status: String = "vacant",
        updatedAt: String = "2026-12-02T10:00:00Z",
    ): String = """
        {
          "id": $id,
          "name": "$name",
          "type": "$type",
          "description": "Piso alto",
          "surface": "$surface",
          "phone": "0981",
          "digicode": "1234",
          "street1": "Av. Siempreviva 742",
          "street2": "",
          "zip_code": "1001",
          "city": "Asunción",
          "state": "Capital",
          "country": "Paraguay",
          "price": "$price",
          "status": "$status",
          "created_at": "2026-12-01T10:00:00Z",
          "updated_at": "$updatedAt"
        }
    """.trimIndent()

    private fun pageJson(items: String, total: Int = 1): String =
        """{"items":[$items],"total":$total,"limit":200,"offset":0}"""

    private fun seedSynced(serverId: Int = 5, localId: String = "local-$serverId") {
        runBlocking {
            database.propertyDao().upsert(
                PropertyEntity(
                    localId = localId,
                    serverId = serverId,
                    name = "Depto",
                    type = "apartment",
                    price = "1000.00",
                    surface = "40.00",
                    status = "vacant",
                    syncStatus = SyncStatus.SYNCED.wire,
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
            )
        }
    }

    @Test
    fun `crear offline guarda en Room encola CREATE con idempotency key y programa sync`() = runBlocking {
        val draft = PropertyDraft(
            name = "Depto Centro",
            type = PropertyKind.APARTMENT,
            city = "Asunción",
            surface = "55.50",
            price = "1500000.00",
        )

        val created = repository.create(draft).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, created.syncStatus)
        assertNull(created.serverId)
        assertEquals("55.50", created.surface)
        assertEquals("1500000.00", created.price)
        assertEquals(1, trigger.calls)

        val stored = database.propertyDao().byLocalId(created.localId)
        assertNotNull(stored)
        assertEquals(SyncStatus.PENDING_CREATE.wire, stored?.syncStatus)

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("CREATE", ops.single().operation)
        assertEquals("PROPERTY", ops.single().entityType)
        assertEquals(created.localId, ops.single().localId)
        assertNotNull(UUID.fromString(ops.single().idempotencyKey))
        assertTrue(ops.single().payloadJson.contains("\"surface\":\"55.50\""))
        assertTrue(ops.single().payloadJson.contains("\"price\":\"1500000.00\""))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `editar offline pendiente actualiza el payload sin duplicar operacion`() = runBlocking {
        seedSynced(serverId = 5, localId = "local-5")

        val first = repository.update(
            "local-5",
            PropertyDraft(name = "Renombrado", type = PropertyKind.APARTMENT, price = "2000.00"),
        ).getOrThrow()
        assertEquals(SyncStatus.PENDING_UPDATE, first.syncStatus)
        assertEquals(5, first.serverId)

        repository.update(
            "local-5",
            PropertyDraft(name = "Renombrado 2", type = PropertyKind.OFFICE, price = "2500.50"),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("UPDATE", ops.single().operation)
        assertTrue(ops.single().payloadJson.contains("Renombrado 2"))
        assertTrue(ops.single().payloadJson.contains("\"type\":\"office\""))
        assertEquals("PENDING_UPDATE", database.propertyDao().byLocalId("local-5")?.syncStatus)
        assertEquals(2, trigger.calls)
    }

    @Test
    fun `crear y luego editar offline mantiene PENDING_CREATE con un solo CREATE`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "Nuevo", type = PropertyKind.ROOM, surface = "12.00"),
        ).getOrThrow()

        val edited = repository.update(
            created.localId,
            PropertyDraft(name = "Nuevo 2", type = PropertyKind.ROOM, surface = "13.50"),
        ).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, edited.syncStatus)
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("CREATE", ops.single().operation)
        assertTrue(ops.single().payloadJson.contains("Nuevo 2"))
        assertTrue(ops.single().payloadJson.contains("13.50"))
    }

    @Test
    fun `borrar sincronizado encola DELETE con snapshot y borrar pendiente lo elimina local`() = runBlocking {
        seedSynced(serverId = 8, localId = "local-8")

        repository.delete("local-8").getOrThrow()

        assertNull(database.propertyDao().byLocalId("local-8"))
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("DELETE", ops.single().operation)
        assertTrue(ops.single().payloadJson.contains("\"id\":8"))

        val created = repository.create(
            PropertyDraft(name = "Sin sync", type = PropertyKind.GARAGE),
        ).getOrThrow()
        repository.delete(created.localId).getOrThrow()

        val remaining = database.pendingSyncOpDao().allFifo()
        assertEquals(1, remaining.size)
        assertEquals("DELETE", remaining.single().operation)
    }

    @Test
    fun `pull delta usa updated_since mapea server_id y preserva pendientes`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-01T00:00:00Z")
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "local-22",
                serverId = 22,
                name = "Local pendiente",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.PENDING_UPDATE.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = pageJson(
                    propertyJson(id = 11) + "," + propertyJson(id = 22, name = "Servidor"),
                    total = 2,
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.target.orEmpty(), request.target.orEmpty().startsWith("/api/v1/properties?"))
        assertTrue(request.target.orEmpty(), request.target.orEmpty().contains("updated_since=2026-12-01"))
        assertTrue(request.target.orEmpty().contains("limit=200"))

        val pulled = database.propertyDao().byServerId(11)
        assertNotNull(pulled)
        assertEquals("Depto Centro", pulled?.name)
        assertEquals("1500000.00", pulled?.price)
        assertEquals(SyncStatus.SYNCED.wire, pulled?.syncStatus)
        assertNotNull(UUID.fromString(pulled?.localId))

        val pending = database.propertyDao().byLocalId("local-22")
        assertEquals("Local pendiente", pending?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, pending?.syncStatus)

        assertEquals("2026-12-02T10:00:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertFalse(database.propertyDao().all().isEmpty())
    }

    @Test
    fun `observa propiedades filtradas por Room y busca por id local`() = runBlocking {
        repository.create(
            PropertyDraft(name = "Depto Centro", type = PropertyKind.APARTMENT, city = "Asunción"),
        ).getOrThrow()
        repository.create(
            PropertyDraft(name = "Oficina Norte", type = PropertyKind.OFFICE, city = "Luque"),
        ).getOrThrow()

        assertEquals(1, repository.observeProperties("centro", null).first().size)
        assertEquals(1, repository.observeProperties("", PropertyKind.OFFICE).first().size)
        val created = repository.observeProperties("", PropertyKind.APARTMENT).first().single()
        assertEquals(created.localId, repository.observeProperty(created.localId).first()?.localId)
    }

    @Test
    fun `pull no pisa una edicion local concurrente`() = runBlocking {
        seedSynced(serverId = 11, localId = "local-11")
        val lookupDone = CountDownLatch(1)
        val releaseLookup = CountDownLatch(1)
        val hookedDao = object : PropertyDao by database.propertyDao() {
            override suspend fun byServerId(serverId: Int): PropertyEntity? {
                val existing = database.propertyDao().byServerId(serverId)
                if (serverId == 11) {
                    lookupDone.countDown()
                    releaseLookup.await(5, TimeUnit.SECONDS)
                }
                return existing
            }
        }
        val concurrent = DefaultPropertyRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = hookedDao,
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = pageJson(propertyJson(id = 11, name = "Servidor")),
            ),
        )

        val pull = async(Dispatchers.IO) { concurrent.pullDelta().getOrThrow() }
        assertTrue(lookupDone.await(5, TimeUnit.SECONDS))
        val localEdit = async(Dispatchers.IO) {
            database.withTransaction {
                val current = database.propertyDao().byServerId(11)!!
                database.propertyDao().upsert(
                    current.copy(name = "Edit local", syncStatus = SyncStatus.PENDING_UPDATE.wire),
                )
            }
        }
        delay(300)
        releaseLookup.countDown()
        pull.await()
        localEdit.await()

        val stored = database.propertyDao().byServerId(11)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.syncStatus)
        assertEquals("Edit local", stored?.name)
    }

    @Test
    fun `si falla encolar la operacion la fila local no queda persistida`() = runBlocking {
        val failing = DefaultPropertyRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.propertyDao(),
            opDao = FailingPendingSyncOpDao(database.pendingSyncOpDao()),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )

        val result = failing.create(PropertyDraft(name = "Sin cola", type = PropertyKind.APARTMENT))

        assertTrue(result.isFailure)
        assertNull(database.propertyDao().all().firstOrNull())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }
}

private class FailingPendingSyncOpDao(
    private val delegate: PendingSyncOpDao,
) : PendingSyncOpDao by delegate {
    override suspend fun insert(op: PendingSyncOpEntity): Long = throw IOException("falla la cola")
}
