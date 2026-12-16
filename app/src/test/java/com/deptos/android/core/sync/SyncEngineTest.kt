package com.deptos.android.core.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.repository.DefaultLeaseRepository
import com.deptos.android.data.repository.DefaultPropertyRepository
import com.deptos.android.data.repository.DefaultTenantRepository
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantPropertyDraft
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.sampleTenantDraft
import com.deptos.android.testing.tenantJson
import com.deptos.android.testing.testJson
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
class SyncEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var propertyRepository: DefaultPropertyRepository
    private lateinit var leaseRepository: DefaultLeaseRepository
    private lateinit var tenantRepository: DefaultTenantRepository
    private lateinit var engine: SyncEngine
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
        val api = deptosApi(server.url("/"))
        propertyRepository = DefaultPropertyRepository(
            api = api,
            db = database,
            dao = database.propertyDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )
        leaseRepository = DefaultLeaseRepository(
            api = api,
            db = database,
            dao = database.leaseDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )
        tenantRepository = DefaultTenantRepository(
            api = api,
            db = database,
            dao = database.tenantDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
        )
        engine = SyncEngine(
            api = api,
            propertyDao = database.propertyDao(),
            leaseDao = database.leaseDao(),
            tenantDao = database.tenantDao(),
            opDao = database.pendingSyncOpDao(),
            propertyRepository = propertyRepository,
            leaseRepository = leaseRepository,
            tenantRepository = tenantRepository,
            json = testJson,
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun propertyJson(id: Int, name: String = "Depto Centro", updatedAt: String = "2026-12-02T10:00:00Z"): String =
        """
        {
          "id": $id,
          "name": "$name",
          "type": "apartment",
          "description": null,
          "surface": "55.50",
          "phone": null,
          "digicode": null,
          "street1": null,
          "street2": null,
          "zip_code": null,
          "city": "Asunción",
          "state": null,
          "country": null,
          "price": "1500000.00",
          "status": "vacant",
          "created_at": "2026-12-01T10:00:00Z",
          "updated_at": "$updatedAt"
        }
        """.trimIndent()

    private fun leaseJson(id: Int, name: String = "Mensual", updatedAt: String = "2026-12-02T10:00:00Z"): String =
        """
        {
          "id": $id,
          "name": "$name",
          "description": null,
          "number_of_terms": 12,
          "time_range": "months",
          "active": true,
          "auto_renew": false,
          "created_at": "2026-12-01T10:00:00Z",
          "updated_at": "$updatedAt"
        }
        """.trimIndent()

    private fun enqueuePullResponses(
        propertyItems: String = "",
        leaseItems: String = "",
        tenantItems: String = "",
    ) {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """{"items":[$propertyItems],"total":${if (propertyItems.isBlank()) 0 else 1},"limit":200,"offset":0}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """{"items":[$leaseItems],"total":${if (leaseItems.isBlank()) 0 else 1},"limit":200,"offset":0}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """{"items":[$tenantItems],"total":${if (tenantItems.isBlank()) 0 else 1},"limit":200,"offset":0}""",
            ),
        )
    }

    private fun takeRequest(expectedMethod: String, expectedPath: String): RecordedRequest {
        val request = server.takeRequest(5, TimeUnit.SECONDS)
        assertNotNull("Se esperaba $expectedMethod $expectedPath", request)
        val taken = request!!
        assertEquals("Método inesperado para $expectedPath", expectedMethod, taken.method)
        assertTrue("Se esperaba $expectedPath y llegó ${taken.target}", taken.target.orEmpty().startsWith(expectedPath))
        return taken
    }

    @Test
    fun `crear propiedad offline se sincroniza con POST idempotente y luego pull delta`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(
                name = "Depto Centro",
                type = PropertyKind.APARTMENT,
                city = "Asunción",
                surface = "55.50",
                price = "1500000.00",
            ),
        ).getOrThrow()
        val queued = database.pendingSyncOpDao().allFifo().single()

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 77),
            ),
        )
        enqueuePullResponses(propertyItems = propertyJson(id = 100, name = "De otro dispositivo"))

        val retry = engine.sync()

        assertFalse(retry)
        val stored = database.propertyDao().byLocalId(created.localId)
        assertEquals(77, stored?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())

        val post = takeRequest("POST", "/api/v1/properties")
        assertEquals("/api/v1/properties", post.target)
        assertEquals(queued.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("\"surface\":\"55.50\""))
        assertTrue(post.bodyText().contains("\"price\":\"1500000.00\""))
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        assertNotNull(database.propertyDao().byServerId(100))
        assertEquals("2026-12-02T10:00:00Z", syncState.lastSyncAt(com.deptos.android.domain.model.SyncEntityType.PROPERTY))
    }

    @Test
    fun `editar propiedad offline envia PATCH al server_id y queda SYNCED`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "local-5",
                serverId = 5,
                name = "Original",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        propertyRepository.update(
            "local-5",
            PropertyDraft(name = "Renombrada", type = PropertyKind.OFFICE, price = "2000.00"),
        ).getOrThrow()

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = propertyJson(id = 5, name = "Renombrada"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val patch = takeRequest("PATCH", "/api/v1/properties/5")
        assertEquals("/api/v1/properties/5", patch.target)
        assertTrue(patch.bodyText().contains("\"name\":\"Renombrada\""))
        assertEquals(SyncStatus.SYNCED.wire, database.propertyDao().byLocalId("local-5")?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `borrar propiedad offline envia DELETE y limpia la op`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "local-9",
                serverId = 9,
                name = "Borrar",
                type = "garage",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        propertyRepository.delete("local-9").getOrThrow()

        server.enqueue(MockResponse(code = 204))
        enqueuePullResponses()

        assertFalse(engine.sync())

        val delete = takeRequest("DELETE", "/api/v1/properties/9")
        assertEquals("/api/v1/properties/9", delete.target)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertNull(database.propertyDao().byLocalId("local-9"))
    }

    @Test
    fun `409 deja FAILED_CONFLICT sin reintento automatico y retry desde UI reenvia`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Duplicada", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val queued = database.pendingSyncOpDao().allFifo().single()

        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("PROPERTY_NAME_EXISTS", "Ya existe una propiedad con ese nombre"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val conflicted = database.propertyDao().byLocalId(created.localId)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, conflicted?.syncStatus)
        val op = database.pendingSyncOpDao().allFifo().single()
        assertNotNull(op.lastError)
        assertEquals(0, op.retryCount)
        takeRequest("POST", "/api/v1/properties")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        enqueuePullResponses()
        assertFalse(engine.sync())
        val secondRunFirst = takeRequest("GET", "/api/v1/properties")
        assertEquals("GET", secondRunFirst.method)
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)

        propertyRepository.retryConflict(created.localId).getOrThrow()
        assertEquals(SyncStatus.PENDING_CREATE.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)
        assertNull(database.pendingSyncOpDao().allFifo().single().lastError)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 88, name = "Duplicada"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())

        val retriedPost = takeRequest("POST", "/api/v1/properties")
        assertEquals("/api/v1/properties", retriedPost.target)
        assertEquals(queued.idempotencyKey, retriedPost.headers["Idempotency-Key"])
        assertEquals(88, database.propertyDao().byLocalId(created.localId)?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)
    }

    @Test
    fun `422 en plantilla de contrato deja FAILED_CONFLICT`() = runBlocking {
        val created = leaseRepository.create(
            LeaseDraft(
                name = "Inválida",
                numberOfTerms = 12,
                timeRange = LeaseTimeRange.MONTHS,
            ),
        ).getOrThrow()

        server.enqueue(
            MockResponse(
                code = 422,
                headers = jsonHeaders(),
                body = errorJson("VALIDATION_ERROR", "number_of_terms fuera de rango"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        assertEquals(
            SyncStatus.FAILED_CONFLICT.wire,
            database.leaseDao().byLocalId(created.localId)?.syncStatus,
        )
        assertNotNull(database.pendingSyncOpDao().latestForLocal(created.localId)?.lastError)
        takeRequest("POST", "/api/v1/leases")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")
        Unit
    }

    @Test
    fun `error 5xx relanza con backoff e incrementa retry_count hasta que vuelve la red`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Depto", type = PropertyKind.APARTMENT),
        ).getOrThrow()

        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )

        assertTrue(engine.sync())

        val entity = database.propertyDao().byLocalId(created.localId)
        assertEquals(SyncStatus.PENDING_CREATE.wire, entity?.syncStatus)
        val failedOp = database.pendingSyncOpDao().allFifo().single()
        assertEquals(1, failedOp.retryCount)
        assertNotNull(failedOp.lastError)
        assertEquals(1, server.requestCount)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 55),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())
        assertEquals(55, database.propertyDao().byLocalId(created.localId)?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `crear plantilla offline envia POST lease con Idempotency-Key`() = runBlocking {
        val created = leaseRepository.create(
            LeaseDraft(
                name = "Mensual",
                numberOfTerms = 12,
                timeRange = LeaseTimeRange.MONTHS,
                active = true,
                autoRenew = true,
            ),
        ).getOrThrow()
        val queued = database.pendingSyncOpDao().allFifo().single()

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = leaseJson(id = 15),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/leases")
        assertEquals("/api/v1/leases", post.target)
        assertEquals(queued.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("\"auto_renew\":true"))
        assertEquals(15, database.leaseDao().byLocalId(created.localId)?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, database.leaseDao().byLocalId(created.localId)?.syncStatus)
        assertEquals(1, leaseRepository.observeLeases().first().size)
    }

    @Test
    fun `pull delta posterior actualiza registros del servidor`() = runBlocking {
        enqueuePullResponses(
            propertyItems = propertyJson(id = 200, name = "Servidor P"),
            leaseItems = leaseJson(id = 300, name = "Servidor L"),
        )

        assertFalse(engine.sync())

        val property = database.propertyDao().byServerId(200)
        assertEquals("Servidor P", property?.name)
        assertEquals(SyncStatus.SYNCED.wire, property?.syncStatus)
        val lease = database.leaseDao().byServerId(300)
        assertEquals("Servidor L", lease?.name)
        assertEquals(SyncStatus.SYNCED.wire, lease?.syncStatus)
    }

    @Test
    fun `pull con un error no retryable y otro retryable mantiene el reintento`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 404,
                headers = jsonHeaders(),
                body = errorJson("NOT_FOUND", "No encontrado"),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )

        assertTrue(engine.sync())

        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 404,
                headers = jsonHeaders(),
                body = errorJson("NOT_FOUND", "No encontrado"),
            ),
        )

        assertTrue(engine.sync())
    }

    @Test
    fun `crear inquilino offline envia POST con Idempotency-Key y guarda hijos del server`() = runBlocking {
        val created = tenantRepository.create(
            sampleTenantDraft(
                name = "Inquilino Sync",
                leaseId = 3,
                reference = "REF-9",
                contacts = listOf(TenantContactDraft(name = "Contacto Uno", phone1 = "0981")),
                properties = listOf(
                    TenantPropertyDraft(propertyId = 5, rent = "1500000.00"),
                ),
            ),
        ).getOrThrow()
        val queued = database.pendingSyncOpDao().allFifo().single()
        assertEquals("TENANT", queued.entityType)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tenantJson(id = 77, name = "Inquilino Sync"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/tenants")
        assertEquals("/api/v1/tenants", post.target)
        assertEquals(queued.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("\"lease_id\":3"))
        assertTrue(post.bodyText().contains("\"property_id\":5"))
        assertTrue(post.bodyText().contains("\"contacts\""))
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        val stored = database.tenantDao().fullByLocalId(created.localId)
        assertEquals(77, stored?.tenant?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, stored?.tenant?.syncStatus)
        assertEquals(1, stored?.contacts?.size)
        assertEquals("Contacto Uno", stored?.contacts?.first()?.name)
        assertEquals(1, stored?.properties?.size)
        assertEquals(1, stored?.deposits?.size)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `409 al crear inquilino deja FAILED_CONFLICT con lastError sin reintento automatico`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Ocupado")).getOrThrow()

        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("CONFLICT_PROPERTY_OCCUPIED", "La propiedad ya está ocupada"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val stored = database.tenantDao().byLocalId(created.localId)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, stored?.syncStatus)
        val op = database.pendingSyncOpDao().allFifo().single()
        assertTrue(op.lastError.orEmpty().contains("ocupada"))
        assertEquals(0, op.retryCount)
        takeRequest("POST", "/api/v1/tenants")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, database.tenantDao().byLocalId(created.localId)?.syncStatus)
    }

    @Test
    fun `422 al actualizar inquilino marca FAILED_CONFLICT`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Original")).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tenantJson(id = 40, name = "Original", contactsJson = "[]", propertiesJson = tenantProps()),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("POST", "/api/v1/tenants")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        tenantRepository.update(created.localId, sampleTenantDraft(name = "Inválido")).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 422,
                headers = jsonHeaders(),
                body = errorJson("VALIDATION_ERROR", "lease_id inválido"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("PATCH", "/api/v1/tenants/40")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")
        assertEquals(
            SyncStatus.FAILED_CONFLICT.wire,
            database.tenantDao().byLocalId(created.localId)?.syncStatus,
        )
        assertNotNull(database.pendingSyncOpDao().latestForLocal(created.localId)?.lastError)
    }

    @Test
    fun `409 CONFLICT_TENANT_HAS_DEPOSITS al borrar restaura snapshot en conflicto`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Con depósitos")).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 55,
                    name = "Con depósitos",
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("POST", "/api/v1/tenants")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        tenantRepository.delete(created.localId).getOrThrow()
        assertNull(database.tenantDao().byLocalId(created.localId))

        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("CONFLICT_TENANT_HAS_DEPOSITS", "El inquilino tiene depósitos"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("DELETE", "/api/v1/tenants/55")
        takeRequest("GET", "/api/v1/properties")
        takeRequest("GET", "/api/v1/leases")
        takeRequest("GET", "/api/v1/tenants")

        val restored = database.tenantDao().fullByLocalId(created.localId)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, restored?.tenant?.syncStatus)
        assertEquals("Con depósitos", restored?.tenant?.name)
        assertEquals(1, restored?.properties?.size)
        assertNotNull(database.pendingSyncOpDao().latestForLocal(created.localId)?.lastError)
    }

    private fun tenantProps(): String =
        """[{"id":2,"property_id":5,"rent":"1500000.00","expenses":[],"entry_date":null,"exit_date":null}]"""

    @Test
    fun `dos sync concurrentes se serializan y no duplican el push`() = runBlocking {
        propertyRepository.create(
            PropertyDraft(name = "Depto", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        val posts = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                    posts.incrementAndGet()
                    postEntered.countDown()
                    if (!releasePost.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó el POST de propiedades")
                    }
                    MockResponse(code = 201, headers = jsonHeaders(), body = propertyJson(id = 77))
                }
                request.target.startsWith("/api/v1/properties") -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = """{"items":[],"total":0,"limit":200,"offset":0}""",
                )
                request.target.startsWith("/api/v1/leases") -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = """{"items":[],"total":0,"limit":200,"offset":0}""",
                )
                request.target.startsWith("/api/v1/tenants") -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = """{"items":[],"total":0,"limit":200,"offset":0}""",
                )
                else -> MockResponse(code = 404)
            }
        }

        val first = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        val second = async(Dispatchers.IO) { engine.sync() }
        delay(300)

        assertEquals(1, posts.get())
        assertFalse(second.isCompleted)

        releasePost.countDown()
        assertFalse(first.await())
        assertFalse(second.await())
        assertEquals(1, posts.get())
    }
}
