package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deleteCheckJson
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.syncPullJson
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
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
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
    private val tokens = SessionTokens()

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
            sessionTokens = tokens,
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
    fun `editar antes de despachar el CREATE reemplaza el payload en el lugar`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "Nuevo", type = PropertyKind.ROOM, surface = "12.00"),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()

        val edited = repository.update(
            created.localId,
            PropertyDraft(name = "Nuevo 2", type = PropertyKind.ROOM, surface = "13.50"),
        ).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, edited.syncStatus)
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertNull(ops[0].dispatchedAt)
        assertTrue(ops[0].payloadJson.contains("Nuevo 2"))
        assertTrue(ops[0].payloadJson.contains("13.50"))

        repository.update(
            created.localId,
            PropertyDraft(name = "Nuevo 3", type = PropertyKind.OFFICE, surface = "14.00"),
        ).getOrThrow()
        val secondOps = database.pendingSyncOpDao().allFifo()
        assertEquals(1, secondOps.size)
        assertEquals(createOp.id, secondOps[0].id)
        assertEquals(createOp.idempotencyKey, secondOps[0].idempotencyKey)
        assertTrue(secondOps[0].payloadJson.contains("Nuevo 3"))
        assertTrue(secondOps[0].payloadJson.contains("14.00"))
    }

    @Test
    fun `editar un CREATE ya despachado conserva el original y encola UPDATE detras`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "Nuevo", type = PropertyKind.ROOM, surface = "12.00"),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 123L)

        repository.update(
            created.localId,
            PropertyDraft(name = "Nuevo 2", type = PropertyKind.ROOM, surface = "13.50"),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(2, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertEquals(createOp.payloadJson, ops[0].payloadJson)
        assertEquals("UPDATE", ops[1].operation)
        assertTrue(ops[1].idempotencyKey != createOp.idempotencyKey)
        assertTrue(ops[1].payloadJson.contains("Nuevo 2"))
        assertTrue(ops[1].payloadJson.contains("13.50"))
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
    fun `borrar con CREATE despachado conserva el CREATE y encola DELETE con server_id nulo`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "En vuelo", type = PropertyKind.GARAGE),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 55L)

        repository.delete(created.localId).getOrThrow()

        assertNull(database.propertyDao().byLocalId(created.localId))
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(2, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertEquals("DELETE", ops[1].operation)
        assertEquals(created.localId, ops[1].localId)
        assertNull(ops[1].serverId)
    }

    @Test
    fun `pull sync procesa propiedades, aplica borrados remotos y preserva pendientes`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-01T00:00:00Z", syncState.generation())
        seedSynced(serverId = 5, localId = "local-5")
        seedSynced(serverId = 6, localId = "local-6")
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
        seedSynced(serverId = 23, localId = "local-23")
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-03T11:30:00Z",
                    propertiesJson = propertyJson(id = 11) + "," + propertyJson(id = 22, name = "Servidor"),
                    removedPropertyIds = listOf(5, 6, 22, 23),
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/sync/pull", request.target)
        assertTrue(request.bodyText().contains("\"since\":\"2026-12-01T00:00:00Z\""))

        val pulled = database.propertyDao().byServerId(11)
        assertNotNull(pulled)
        assertEquals("Depto Centro", pulled?.name)
        assertEquals("1500000.00", pulled?.price)
        assertEquals(SyncStatus.SYNCED.wire, pulled?.syncStatus)
        assertNotNull(UUID.fromString(pulled?.localId))

        val pending = database.propertyDao().byLocalId("local-22")
        assertEquals("Local pendiente", pending?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, pending?.syncStatus)

        assertNull(database.propertyDao().byServerId(5))
        assertNull(database.propertyDao().byServerId(6))
        assertNull(database.propertyDao().byServerId(23))
        assertEquals("2026-12-03T11:30:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `pull no resucita una propiedad con DELETE pendiente`() = runBlocking {
        seedSynced(serverId = 8, localId = "local-8")
        repository.delete("local-8").getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    propertiesJson = propertyJson(id = 8),
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        assertNull(database.propertyDao().byServerId(8))
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("DELETE", ops.single().operation)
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
            sessionTokens = tokens,
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(propertiesJson = propertyJson(id = 11, name = "Servidor")),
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
            sessionTokens = tokens,
        )

        val result = failing.create(PropertyDraft(name = "Sin cola", type = PropertyKind.APARTMENT))

        assertTrue(result.isFailure)
        assertNull(database.propertyDao().all().firstOrNull())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `pull que termina tras limpiar la sesion no escribe el cursor anterior`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target == "/api/v1/sync/pull") {
                    entered.countDown()
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó el pull de propiedades")
                    }
                    return MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = syncPullJson(serverTime = "2026-12-09T10:00:00Z"),
                    )
                }
                return MockResponse(code = 404)
            }
        }

        val job = async(Dispatchers.IO) { repository.pullDelta() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        syncState.resetForSession()
        release.countDown()
        job.await()

        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `editar dos veces campos distintos acumula ambos en el payload UPDATE`() = runBlocking {
        seedSynced(serverId = 5, localId = "local-5")
        repository.update(
            "local-5",
            PropertyDraft(name = "Depto", type = PropertyKind.APARTMENT, price = "2000.00", surface = "40.00"),
        ).getOrThrow()
        repository.update(
            "local-5",
            PropertyDraft(
                name = "Depto",
                type = PropertyKind.APARTMENT,
                price = "2000.00",
                surface = "40.00",
                city = "Asunción",
            ),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("UPDATE", ops.single().operation)
        assertTrue(ops.single().payloadJson.contains("\"price\":\"2000.00\""))
        assertTrue(ops.single().payloadJson.contains("\"city\":\"Asunción\""))
    }

    @Test
    fun `applyPull procesa propiedades, borrados remotos y avanza el cursor`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-01T00:00:00Z", syncState.generation())
        seedSynced(serverId = 6, localId = "local-6")
        val response = SyncPullResponseDto(
            serverTime = "2026-12-05T10:00:00Z",
            properties = listOf(PropertyDto(id = 11, name = "Remota", type = "apartment")),
            removedPropertyIds = listOf(6),
        )

        repository.applyPull(response, tokens.sessionId).getOrThrow()

        assertNull(database.propertyDao().byServerId(6))
        assertNotNull(database.propertyDao().byServerId(11))
        assertEquals("2026-12-05T10:00:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `applyPull con sesion cambiada no escribe ni avanza el cursor`() = runBlocking {
        val sessionId = tokens.sessionId
        tokens.advanceSession()
        val response = SyncPullResponseDto(
            serverTime = "2026-12-07T10:00:00Z",
            properties = listOf(PropertyDto(id = 13, name = "Remota", type = "apartment")),
        )

        val result = repository.applyPull(response, sessionId)

        assertTrue(result.isFailure)
        assertNull(database.propertyDao().byServerId(13))
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `descartar conflicto con servidor restaura la version remota y limpia la cola`() = runBlocking {
        seedSynced(serverId = 5, localId = "local-5")
        repository.update(
            "local-5",
            PropertyDraft(name = "Cambio local", type = PropertyKind.APARTMENT, price = "9999.00"),
        ).getOrThrow()
        database.propertyDao().upsert(
            database.propertyDao().byLocalId("local-5")!!.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = propertyJson(id = 5, name = "Version servidor", price = "1500000.00"),
            ),
        )

        repository.discardLocalChange("local-5").getOrThrow()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/properties/5", request.target)
        val stored = database.propertyDao().byLocalId("local-5")
        assertNotNull(stored)
        assertEquals("Version servidor", stored?.name)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertEquals("1500000.00", stored?.price)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `descartar un alta local pendiente elimina la fila sin llamar al servidor`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "Solo local", type = PropertyKind.ROOM),
        ).getOrThrow()

        repository.discardLocalChange(created.localId).getOrThrow()

        assertNull(database.propertyDao().byLocalId(created.localId))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `applyPull con fallo al aplicar no avanza el cursor`() = runBlocking {
        val failingDao = object : PropertyDao by database.propertyDao() {
            override suspend fun byServerId(serverId: Int): PropertyEntity? =
                throw IOException("falla la lectura")
        }
        val failing = DefaultPropertyRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = failingDao,
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            sessionTokens = tokens,
        )
        val response = SyncPullResponseDto(
            serverTime = "2026-12-06T10:00:00Z",
            properties = listOf(PropertyDto(id = 12, name = "Remota", type = "apartment")),
        )

        assertTrue(failing.applyPull(response, tokens.sessionId).isFailure)
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `deleteCheck consulta dependencias y mapea conteos`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = deleteCheckJson(
                    resource = "property",
                    id = 11,
                    name = "Depto Centro",
                    blocked = true,
                    reason = "La propiedad está asignada a un inquilino.",
                    countsJson = "{\"tenant_assignments\":2,\"active_tenants\":1}",
                ),
            ),
        )

        val check = repository.deleteCheck(11).getOrThrow()

        assertEquals("property", check.resource)
        assertEquals(11, check.id)
        assertEquals("Depto Centro", check.name)
        assertTrue(check.blocked)
        assertEquals("La propiedad está asignada a un inquilino.", check.reason)
        assertEquals(2, check.counts["tenant_assignments"])
        assertEquals(1, check.counts["active_tenants"])
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/properties/11/delete-check", request.target)
    }

    @Test
    fun `deleteCheck propaga el error del servidor`() = runBlocking {
        server.enqueue(
            MockResponse(code = 404, headers = jsonHeaders(), body = errorJson("NOT_FOUND", "Propiedad no encontrada.")),
        )

        val result = repository.deleteCheck(99)

        assertTrue(result.isFailure)
    }

    @Test
    fun `duplicateWarning detecta nombre repetido y create lo propaga`() = runBlocking {
        val first = repository.create(
            PropertyDraft(name = "Casa 1", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        assertNull(first.duplicateWarning)

        val second = repository.create(
            PropertyDraft(name = " casa 1 ", type = PropertyKind.OFFICE),
        ).getOrThrow()

        val warning = second.duplicateWarning
        assertNotNull(warning)
        assertEquals(listOf("name"), warning?.fields)
        assertEquals(first.name, warning?.matches?.single()?.name)
        assertEquals("", warning?.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `duplicateWarning al editar excluye la propia propiedad`() = runBlocking {
        val created = repository.create(
            PropertyDraft(name = "Casa 1", type = PropertyKind.APARTMENT),
        ).getOrThrow()

        val updated = repository.update(
            created.localId,
            PropertyDraft(name = "Casa 1", type = PropertyKind.OFFICE),
        ).getOrThrow()

        assertNull(updated.duplicateWarning)
    }

    @Test
    fun `persiste parentId y floor en create, update y al borrar edificio desvincula hijas`() = runBlocking {
        val building = repository.create(
            PropertyDraft(name = "Torre Sur", type = PropertyKind.BUILDING),
        ).getOrThrow()
        database.propertyDao().upsert(
            database.propertyDao().byLocalId(building.localId)!!.copy(
                serverId = 10,
                syncStatus = "SYNCED",
            ),
        )

        val unit = repository.create(
            PropertyDraft(
                name = "Depto 2A",
                type = PropertyKind.APARTMENT,
                parentId = 10,
                floor = "2",
            ),
        ).getOrThrow()
        assertEquals(10, unit.parentId)
        assertEquals("2", unit.floor)

        val updated = repository.update(
            unit.localId,
            PropertyDraft(
                name = "Depto 2A",
                type = PropertyKind.APARTMENT,
                parentId = 10,
                floor = "PB",
            ),
        ).getOrThrow()
        assertEquals("PB", updated.floor)

        repository.delete(building.localId).getOrThrow()
        val unlinked = database.propertyDao().byLocalId(unit.localId)
        assertNull(unlinked?.parentId)
    }
}

private class FailingPendingSyncOpDao(
    private val delegate: PendingSyncOpDao,
) : PendingSyncOpDao by delegate {
    override suspend fun insert(op: PendingSyncOpEntity): Long = throw IOException("falla la cola")
}
