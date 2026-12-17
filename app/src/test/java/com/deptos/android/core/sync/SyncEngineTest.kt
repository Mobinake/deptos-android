package com.deptos.android.core.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.DocumentEntity
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.local.RoomSessionLocalStore
import com.deptos.android.data.local.TemplateEntity
import com.deptos.android.data.local.TenantEntity
import com.deptos.android.data.local.TenantPropertyEntity
import com.deptos.android.data.repository.DefaultDashboardRepository
import com.deptos.android.data.repository.DefaultDocumentRepository
import com.deptos.android.data.repository.DefaultLeaseRepository
import com.deptos.android.data.repository.DefaultTemplateRepository
import com.deptos.android.data.repository.DefaultPropertyRepository
import com.deptos.android.data.repository.DefaultRentRepository
import com.deptos.android.data.repository.DefaultTenantRepository
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantPropertyDraft
import com.deptos.android.testing.FakeDashboardRepository
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.activityMonthJson
import com.deptos.android.testing.activityTenantJson
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.dashboardActivityJson
import com.deptos.android.testing.dashboardSummaryJson
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.templateJson
import com.deptos.android.testing.documentJson
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.todoJson
import com.deptos.android.testing.todosJson
import com.deptos.android.testing.renewHeaders
import com.deptos.android.testing.rentSummaryJson
import com.deptos.android.testing.sampleTenantDraft
import com.deptos.android.testing.syncPullJson
import com.deptos.android.testing.tenantJson
import com.deptos.android.testing.testJson
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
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
    private lateinit var rentRepository: DefaultRentRepository
    private lateinit var templateRepository: DefaultTemplateRepository
    private lateinit var documentRepository: DefaultDocumentRepository
    private lateinit var engine: SyncEngine
    private lateinit var api: DeptosApi
    private val networkMonitor = FakeNetworkMonitor(true)
    private val trigger = RecordingSyncTrigger()
    private val syncState = MemorySyncStateStorage()
    private val tokens = SessionTokens()
    private val dashboard = FakeDashboardRepository()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val api = deptosApi(server.url("/"))
        this.api = api
        propertyRepository = DefaultPropertyRepository(
            api = api,
            db = database,
            dao = database.propertyDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            sessionTokens = tokens,
        )
        leaseRepository = DefaultLeaseRepository(
            api = api,
            db = database,
            dao = database.leaseDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            sessionTokens = tokens,
        )
        tenantRepository = DefaultTenantRepository(
            api = api,
            db = database,
            dao = database.tenantDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )
        rentRepository = DefaultRentRepository(
            api = api,
            db = database,
            dao = database.rentDao(),
            syncState = syncState,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )
        templateRepository = DefaultTemplateRepository(
            api = api,
            dao = database.templateDao(),
            json = testJson,
        )
        documentRepository = DefaultDocumentRepository(
            context = context,
            api = api,
            dao = database.documentDao(),
        )
        engine = buildEngine()
    }

    private fun buildEngine(
        opDao: PendingSyncOpDao = database.pendingSyncOpDao(),
        state: SyncStateStorage = syncState,
        dashboardRepository: com.deptos.android.domain.repository.DashboardRepository = dashboard,
    ): SyncEngine = SyncEngine(
        api = api,
        db = database,
        propertyDao = database.propertyDao(),
        leaseDao = database.leaseDao(),
        tenantDao = database.tenantDao(),
        opDao = opDao,
        propertyRepository = propertyRepository,
        leaseRepository = leaseRepository,
        tenantRepository = tenantRepository,
        rentRepository = rentRepository,
        dashboardRepository = dashboardRepository,
        templateRepository = templateRepository,
        documentRepository = documentRepository,
        json = testJson,
        sessionTokens = tokens,
        syncState = state,
    )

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
                body = syncPullJson(
                    propertiesJson = propertyItems,
                    leasesJson = leaseItems,
                    tenantsJson = tenantItems,
                ),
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
        takeRequest("POST", "/api/v1/sync/pull")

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
        takeRequest("POST", "/api/v1/sync/pull")

        enqueuePullResponses()
        assertFalse(engine.sync())
        val secondRunFirst = takeRequest("POST", "/api/v1/sync/pull")
        assertEquals("POST", secondRunFirst.method)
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
        takeRequest("POST", "/api/v1/sync/pull")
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
        val generation = syncState.generation()
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-01T00:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-01T00:00:01Z", generation)
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-01T00:00:02Z", generation)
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
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(),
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
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(),
            ),
        )

        assertTrue(engine.sync())
        assertEquals(6, server.requestCount)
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
        takeRequest("POST", "/api/v1/sync/pull")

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
        takeRequest("POST", "/api/v1/sync/pull")

        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("POST", "/api/v1/sync/pull")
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
        takeRequest("POST", "/api/v1/sync/pull")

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
        takeRequest("POST", "/api/v1/sync/pull")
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
        takeRequest("POST", "/api/v1/sync/pull")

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
        takeRequest("POST", "/api/v1/sync/pull")

        val restored = database.tenantDao().fullByLocalId(created.localId)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, restored?.tenant?.syncStatus)
        assertEquals("Con depósitos", restored?.tenant?.name)
        assertEquals(1, restored?.properties?.size)
        assertNotNull(database.pendingSyncOpDao().latestForLocal(created.localId)?.lastError)
    }

    private fun tenantProps(): String =
        """[{"id":2,"property_id":5,"rent":"1500000.00","expenses":[],"entry_date":null,"exit_date":null}]"""

    private fun emptyPage(): MockResponse = MockResponse(
        code = 200,
        headers = jsonHeaders(),
        body = syncPullJson(),
    )

    private fun seedSyncedTenant(
        localId: String,
        serverId: Int,
        name: String = "Original",
        endDate: String = "2026-12-31",
        renewalCount: Int = 0,
        lastRenewedAt: String? = null,
    ) {
        runBlocking {
            database.tenantDao().replaceWithChildren(
                entity = TenantEntity(
                    localId = localId,
                    serverId = serverId,
                    reference = "REF-$serverId",
                    leaseId = 3,
                    name = name,
                    beginDate = "2026-01-01",
                    endDate = endDate,
                    renewalCount = renewalCount,
                    lastRenewedAt = lastRenewedAt,
                    status = "active",
                    syncStatus = SyncStatus.SYNCED.wire,
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
                contacts = emptyList(),
                properties = listOf(
                    TenantPropertyEntity(
                        tenantLocalId = localId,
                        propertyId = 5,
                        rent = "1500000.00",
                    ),
                ),
                deposits = emptyList(),
            )
        }
    }

    @Test
    fun `respuesta de PATCH de inquilino no borra depositos confirmados durante el vuelo`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        tenantRepository.update("local-21", sampleTenantDraft(name = "Editado")).getOrThrow()
        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/tenants/21/deposits" && request.method == "POST" -> MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
                    )
                    target == "/api/v1/tenants/21" && request.method == "GET" -> MockResponse(
                        code = 500,
                        headers = jsonHeaders(),
                        body = errorJson("UNAVAILABLE", "Servicio no disponible"),
                    )
                    target == "/api/v1/tenants/21" && request.method == "PATCH" -> {
                        patchEntered.countDown()
                        if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el PATCH de inquilinos")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = tenantJson(
                                id = 21,
                                name = "Editado",
                                depositBalance = "1500000.00",
                                contactsJson = "[]",
                                propertiesJson = tenantProps(),
                            ),
                        )
                    }
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "100000.00",
                date = "2026-01-05",
                paymentType = PaymentType.TRANSFER,
            ),
            "key-deposito",
        ).getOrThrow()
        val during = database.tenantDao().fullByLocalId("local-21")
        assertEquals(listOf(31), during?.deposits?.map { it.serverId })
        assertEquals("100000.00", during?.tenant?.depositBalance)
        releasePatch.countDown()
        assertFalse(syncJob.await())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado", stored?.tenant?.name)
        assertEquals(SyncStatus.SYNCED.wire, stored?.tenant?.syncStatus)
        assertEquals("100000.00", stored?.tenant?.depositBalance)
        assertEquals(listOf(31), stored?.deposits?.map { it.serverId })
    }

    @Test
    fun `edicion de inquilino durante PATCH en vuelo no se pierde ni se revierte`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        tenantRepository.update("local-21", sampleTenantDraft(name = "Edit 1")).getOrThrow()
        val oldOp = database.pendingSyncOpDao().allFifo().single()

        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        val patchBodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/tenants/21") && request.method == "PATCH" -> {
                        patchBodies += request.bodyText()
                        if (patchBodies.size == 1) {
                            patchEntered.countDown()
                            if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                                throw AssertionError("No se liberó el PATCH de inquilinos")
                            }
                            MockResponse(
                                code = 200,
                                headers = jsonHeaders(),
                                body = tenantJson(
                                    id = 21,
                                    name = "Edit 1",
                                    contactsJson = "[]",
                                    propertiesJson = tenantProps(),
                                ),
                            )
                        } else {
                            MockResponse(
                                code = 200,
                                headers = jsonHeaders(),
                                body = tenantJson(
                                    id = 21,
                                    name = "Edit 2",
                                    contactsJson = "[]",
                                    propertiesJson = tenantProps(),
                                ),
                            )
                        }
                    }
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.update("local-21", sampleTenantDraft(name = "Edit 2")).getOrThrow()
        val newOp = database.pendingSyncOpDao().latestForLocal("local-21")
        assertNotNull(newOp)
        assertTrue(oldOp.id != newOp!!.id)
        assertTrue(newOp.payloadJson.contains("Edit 2"))
        releasePatch.countDown()
        assertFalse(syncJob.await())

        val mid = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Edit 2", mid?.tenant?.name)
        assertEquals(21, mid?.tenant?.serverId)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, mid?.tenant?.syncStatus)
        assertEquals(newOp.id, database.pendingSyncOpDao().latestForLocal("local-21")?.id)

        assertFalse(engine.sync())
        assertEquals(2, patchBodies.size)
        assertTrue(patchBodies[1].contains("Edit 2"))
        val final = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Edit 2", final?.tenant?.name)
        assertEquals(SyncStatus.SYNCED.wire, final?.tenant?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `edicion de propiedad durante POST en vuelo conserva la edicion y convierte la op a UPDATE`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Original", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val oldOp = database.pendingSyncOpDao().allFifo().single()

        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        val bodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                        bodies += request.bodyText()
                        postEntered.countDown()
                        if (!releasePost.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el POST de propiedades")
                        }
                        MockResponse(
                            code = 201,
                            headers = jsonHeaders(),
                            body = propertyJson(id = 77, name = "Original"),
                        )
                    }
                    target.startsWith("/api/v1/properties/77") && request.method == "PATCH" -> {
                        bodies += request.bodyText()
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = propertyJson(id = 77, name = "Editada en vuelo"),
                        )
                    }
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        propertyRepository.update(
            created.localId,
            PropertyDraft(name = "Editada en vuelo", type = PropertyKind.OFFICE),
        ).getOrThrow()
        val newOp = database.pendingSyncOpDao().latestForLocal(created.localId)
        assertNotNull(newOp)
        assertTrue(oldOp.id != newOp!!.id)
        releasePost.countDown()
        assertFalse(syncJob.await())

        val mid = database.propertyDao().byLocalId(created.localId)
        assertEquals("Editada en vuelo", mid?.name)
        assertEquals(77, mid?.serverId)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, mid?.syncStatus)
        val pending = database.pendingSyncOpDao().latestForLocal(created.localId)
        assertEquals("UPDATE", pending?.operation)

        assertFalse(engine.sync())
        val final = database.propertyDao().byLocalId(created.localId)
        assertEquals("Editada en vuelo", final?.name)
        assertEquals(SyncStatus.SYNCED.wire, final?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertTrue(bodies.last().contains("Editada en vuelo"))
    }

    @Test
    fun `503 durante edicion en vuelo no revierte el payload nuevo`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        tenantRepository.update("local-21", sampleTenantDraft(name = "Viejo")).getOrThrow()
        val oldOp = database.pendingSyncOpDao().allFifo().single()

        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/tenants/21") && request.method == "PATCH" -> {
                        patchEntered.countDown()
                        if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el PATCH de inquilinos")
                        }
                        MockResponse(
                            code = 503,
                            headers = jsonHeaders(),
                            body = errorJson("UNAVAILABLE", "Servicio no disponible"),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.update("local-21", sampleTenantDraft(name = "Nuevo")).getOrThrow()
        val newOp = database.pendingSyncOpDao().latestForLocal("local-21")
        assertNotNull(newOp)
        assertTrue(oldOp.id != newOp!!.id)
        releasePatch.countDown()
        assertTrue(syncJob.await())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Nuevo", stored?.tenant?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.tenant?.syncStatus)
        val pending = database.pendingSyncOpDao().latestForLocal("local-21")
        assertEquals(newOp.id, pending?.id)
        assertTrue(pending?.payloadJson.orEmpty().contains("Nuevo"))
        assertEquals(0, pending?.retryCount)
        assertNull(pending?.lastError)
    }

    @Test
    fun `logout durante request en vuelo descarta la respuesta y no repuebla inquilinos`() = runBlocking {
        tenantRepository.create(sampleTenantDraft(name = "Privado")).getOrThrow()
        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/tenants") && request.method == "POST" -> {
                        postEntered.countDown()
                        if (!releasePost.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el POST de inquilinos")
                        }
                        MockResponse(
                            code = 201,
                            headers = jsonHeaders(),
                            body = tenantJson(id = 77, name = "Privado"),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        val before = tokens.sessionId
        RoomSessionLocalStore(database, tokens, syncState).clearLocalData()
        assertTrue(tokens.sessionId > before)
        releasePost.countDown()
        assertFalse(syncJob.await())

        assertTrue(database.tenantDao().all().isEmpty())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `respuesta de pull tras logout no repuebla inquilinos`() = runBlocking {
        val tenantsEntered = CountDownLatch(1)
        val releaseTenants = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/sync/pull" && request.method == "POST" -> {
                        tenantsEntered.countDown()
                        if (!releaseTenants.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el pull de inquilinos")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = syncPullJson(tenantsJson = tenantJson(id = 31, name = "Remoto")),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(tenantsEntered.await(5, TimeUnit.SECONDS))
        RoomSessionLocalStore(database, tokens, syncState).clearLocalData()
        releaseTenants.countDown()
        assertFalse(syncJob.await())

        assertTrue(database.tenantDao().all().isEmpty())
        assertNull(database.tenantDao().byServerId(31))
    }

    @Test
    fun `create con respuesta perdida y edicion envia create original y luego update con B`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Versión A", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()

        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        val failedPost = takeRequest("POST", "/api/v1/properties")
        assertEquals(createOp.idempotencyKey, failedPost.headers["Idempotency-Key"])
        assertTrue(failedPost.bodyText().contains("Versión A"))
        assertEquals(SyncStatus.PENDING_CREATE.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)
        assertNotNull(database.pendingSyncOpDao().allFifo().single().dispatchedAt)

        propertyRepository.update(
            created.localId,
            PropertyDraft(name = "Versión B", type = PropertyKind.OFFICE),
        ).getOrThrow()
        val queued = database.pendingSyncOpDao().allFifo()
        assertEquals(2, queued.size)
        assertEquals(createOp.idempotencyKey, queued[0].idempotencyKey)
        assertTrue(queued[1].idempotencyKey != createOp.idempotencyKey)
        assertTrue(queued[0].payloadJson.contains("Versión A"))
        assertTrue(queued[1].payloadJson.contains("Versión B"))
        assertEquals(SyncStatus.PENDING_CREATE.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 77, name = "Versión A"),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = propertyJson(id = 77, name = "Versión B"),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/properties")
        assertEquals(createOp.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("Versión A"))
        val patch = takeRequest("PATCH", "/api/v1/properties/77")
        assertTrue(patch.bodyText().contains("Versión B"))
        takeRequest("POST", "/api/v1/sync/pull")

        val final = database.propertyDao().byLocalId(created.localId)
        assertEquals("Versión B", final?.name)
        assertEquals(77, final?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, final?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `borrar propiedad durante create en vuelo encola DELETE con el snapshot del server`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Se borra", type = PropertyKind.GARAGE),
        ).getOrThrow()
        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        val deleteSeen = CountDownLatch(1)
        val deleteTarget = java.util.concurrent.atomic.AtomicReference<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                        postEntered.countDown()
                        if (!releasePost.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el POST de propiedades")
                        }
                        MockResponse(
                            code = 201,
                            headers = jsonHeaders(),
                            body = propertyJson(id = 77, name = "Se borra"),
                        )
                    }
                    target.startsWith("/api/v1/properties/77") && request.method == "DELETE" -> {
                        deleteTarget.set(target)
                        deleteSeen.countDown()
                        MockResponse(code = 204)
                    }
                    target == "/api/v1/sync/pull" && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        propertyRepository.delete(created.localId).getOrThrow()
        assertNull(database.propertyDao().byLocalId(created.localId))
        releasePost.countDown()
        assertFalse(syncJob.await())

        assertTrue(deleteSeen.await(5, TimeUnit.SECONDS))
        assertEquals("/api/v1/properties/77", deleteTarget.get())
        assertNull(database.propertyDao().byServerId(77))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `borrar inquilino durante create en vuelo encola DELETE con el snapshot del server`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Se borra")).getOrThrow()
        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        val deleteSeen = CountDownLatch(1)
        val deleteTarget = java.util.concurrent.atomic.AtomicReference<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/tenants") && request.method == "POST" -> {
                        postEntered.countDown()
                        if (!releasePost.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el POST de inquilinos")
                        }
                        MockResponse(
                            code = 201,
                            headers = jsonHeaders(),
                            body = tenantJson(id = 77, name = "Se borra"),
                        )
                    }
                    target.startsWith("/api/v1/tenants/77") && request.method == "DELETE" -> {
                        deleteTarget.set(target)
                        deleteSeen.countDown()
                        MockResponse(code = 204)
                    }
                    target == "/api/v1/sync/pull" && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.delete(created.localId).getOrThrow()
        assertNull(database.tenantDao().byLocalId(created.localId))
        releasePost.countDown()
        assertFalse(syncJob.await())

        assertTrue(deleteSeen.await(5, TimeUnit.SECONDS))
        assertEquals("/api/v1/tenants/77", deleteTarget.get())
        assertNull(database.tenantDao().byServerId(77))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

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
                request.target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> MockResponse(
                    code = 200,
                    headers = jsonHeaders(),
                    body = syncPullJson(),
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

    @Test
    fun `create offline editado antes de sync envia un solo POST con el draft final`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Borrador A", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        propertyRepository.update(
            created.localId,
            PropertyDraft(name = "Borrador B", type = PropertyKind.OFFICE),
        ).getOrThrow()
        val single = database.pendingSyncOpDao().allFifo().single()
        assertEquals("CREATE", single.operation)
        assertTrue(single.payloadJson.contains("Borrador B"))

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 77, name = "Borrador B"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/properties")
        assertEquals(single.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("Borrador B"))
        takeRequest("POST", "/api/v1/sync/pull")
        assertEquals(2, server.requestCount)
        val stored = database.propertyDao().byLocalId(created.localId)
        assertEquals(77, stored?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `409 al crear con edicion en vuelo conserva el draft nuevo y marca FAILED_CONFLICT`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Original", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        val postEntered = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                        postEntered.countDown()
                        if (!releasePost.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el POST de propiedades")
                        }
                        MockResponse(
                            code = 409,
                            headers = jsonHeaders(),
                            body = errorJson("PROPERTY_NAME_EXISTS", "Ya existe una propiedad con ese nombre"),
                        )
                    }
                    target == "/api/v1/sync/pull" && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(postEntered.await(5, TimeUnit.SECONDS))
        propertyRepository.update(
            created.localId,
            PropertyDraft(name = "Draft nuevo", type = PropertyKind.OFFICE),
        ).getOrThrow()
        releasePost.countDown()
        assertFalse(syncJob.await())

        val stored = database.propertyDao().byLocalId(created.localId)
        assertEquals("Draft nuevo", stored?.name)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, stored?.syncStatus)
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(2, ops.size)
        val createAfter = ops.first { it.id == createOp.id }
        assertNull(createAfter.dispatchedAt)
        assertEquals(0, createAfter.retryCount)
        assertNotNull(createAfter.lastError)
        assertTrue(ops.any { it.operation == "UPDATE" && it.payloadJson.contains("Draft nuevo") })

        propertyRepository.retryConflict(created.localId).getOrThrow()
        val collapsed = database.pendingSyncOpDao().allFifo()
        assertEquals(1, collapsed.size)
        assertEquals("CREATE", collapsed.single().operation)
        assertEquals(createOp.idempotencyKey, collapsed.single().idempotencyKey)
        assertTrue(collapsed.single().payloadJson.contains("Draft nuevo"))
        assertEquals(SyncStatus.PENDING_CREATE.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)
    }

    @Test
    fun `create rechazado 409 y editado antes de reintentar envia el draft corregido`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Malo", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("PROPERTY_NAME_EXISTS", "Ya existe"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("POST", "/api/v1/properties")
        takeRequest("POST", "/api/v1/sync/pull")
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)

        propertyRepository.update(
            created.localId,
            PropertyDraft(name = "Corregido", type = PropertyKind.OFFICE),
        ).getOrThrow()
        val editedOps = database.pendingSyncOpDao().allFifo()
        assertEquals(1, editedOps.size)
        assertEquals(createOp.id, editedOps.single().id)
        assertEquals(createOp.idempotencyKey, editedOps.single().idempotencyKey)
        assertTrue(editedOps.single().payloadJson.contains("Corregido"))
        assertNull(editedOps.single().dispatchedAt)
        assertEquals(SyncStatus.FAILED_CONFLICT.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)

        propertyRepository.retryConflict(created.localId).getOrThrow()
        assertEquals(SyncStatus.PENDING_CREATE.wire, database.propertyDao().byLocalId(created.localId)?.syncStatus)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 88, name = "Corregido"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/properties")
        assertEquals(createOp.idempotencyKey, post.headers["Idempotency-Key"])
        assertTrue(post.bodyText().contains("Corregido"))
        takeRequest("POST", "/api/v1/sync/pull")
        val stored = database.propertyDao().byLocalId(created.localId)
        assertEquals(88, stored?.serverId)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `cambio de sesion entre operaciones aborta el sync sin enviar la siguiente`() = runBlocking {
        propertyRepository.create(PropertyDraft(name = "Primera", type = PropertyKind.APARTMENT)).getOrThrow()
        propertyRepository.create(PropertyDraft(name = "Segunda", type = PropertyKind.OFFICE)).getOrThrow()
        assertEquals(2, database.pendingSyncOpDao().allFifo().size)
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val posts = AtomicInteger(0)
        val pulls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                    posts.incrementAndGet()
                    firstEntered.countDown()
                    if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó el POST de propiedades")
                    }
                    MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = propertyJson(id = 71, name = "Primera"),
                    )
                }
                request.target == "/api/v1/sync/pull" && request.method == "POST" -> {
                    pulls.incrementAndGet()
                    emptyPage()
                }
                else -> MockResponse(code = 404)
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(firstEntered.await(5, TimeUnit.SECONDS))
        tokens.advanceSession()
        releaseFirst.countDown()
        assertFalse(syncJob.await())

        assertEquals(1, posts.get())
        assertEquals(0, pulls.get())
        assertEquals(1, server.requestCount)
        assertEquals(2, database.pendingSyncOpDao().allFifo().size)
    }

    @Test
    fun `create con respuesta perdida y delete posterior termina borrando en el server`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Perdido", type = PropertyKind.GARAGE),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/properties")
        val dispatched = database.pendingSyncOpDao().allFifo().single()
        assertNotNull(dispatched.dispatchedAt)

        propertyRepository.delete(created.localId).getOrThrow()
        assertNull(database.propertyDao().byLocalId(created.localId))
        val opsAfterDelete = database.pendingSyncOpDao().allFifo()
        assertEquals(2, opsAfterDelete.size)
        assertEquals("CREATE", opsAfterDelete[0].operation)
        assertEquals("DELETE", opsAfterDelete[1].operation)
        assertNull(opsAfterDelete[1].serverId)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = propertyJson(id = 77, name = "Perdido"),
            ),
        )
        server.enqueue(MockResponse(code = 204))
        enqueuePullResponses()
        assertFalse(engine.sync())

        val post = takeRequest("POST", "/api/v1/properties")
        assertEquals(dispatched.idempotencyKey, post.headers["Idempotency-Key"])
        val delete = takeRequest("DELETE", "/api/v1/properties/77")
        assertEquals("/api/v1/properties/77", delete.target)
        takeRequest("POST", "/api/v1/sync/pull")
        assertNull(database.propertyDao().byServerId(77))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `create de inquilino con respuesta perdida y delete posterior termina borrando en el server`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Perdido")).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/tenants")
        assertNotNull(database.pendingSyncOpDao().allFifo().single().dispatchedAt)

        tenantRepository.delete(created.localId).getOrThrow()
        assertNull(database.tenantDao().byLocalId(created.localId))
        val opsAfterDelete = database.pendingSyncOpDao().allFifo()
        assertEquals(2, opsAfterDelete.size)
        assertEquals("CREATE", opsAfterDelete[0].operation)
        assertEquals("DELETE", opsAfterDelete[1].operation)
        assertNull(opsAfterDelete[1].serverId)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = tenantJson(id = 77, name = "Perdido"),
            ),
        )
        server.enqueue(MockResponse(code = 204))
        enqueuePullResponses()
        assertFalse(engine.sync())

        takeRequest("POST", "/api/v1/tenants")
        val delete = takeRequest("DELETE", "/api/v1/tenants/77")
        assertEquals("/api/v1/tenants/77", delete.target)
        takeRequest("POST", "/api/v1/sync/pull")
        assertNull(database.tenantDao().byServerId(77))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `cursores iguales hacen un solo pull y aplican las tres entidades con sus borrados`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "local-202",
                serverId = 202,
                name = "Borrar remoto",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-07T10:00:00Z",
                    propertiesJson = propertyJson(id = 201, name = "Servidor P"),
                    leasesJson = leaseJson(id = 301, name = "Servidor L"),
                    tenantsJson = tenantJson(id = 401, name = "Servidor T"),
                    rentsJson = rentSummaryJson(id = 501, tenantId = 401, tenantName = "Servidor T"),
                    removedPropertyIds = listOf(202),
                ),
            ),
        )

        assertFalse(engine.sync())

        assertEquals(1, server.requestCount)
        assertNotNull(database.propertyDao().byServerId(201))
        assertNull(database.propertyDao().byServerId(202))
        assertNotNull(database.leaseDao().byServerId(301))
        assertNotNull(database.tenantDao().byServerId(401))
        assertNotNull(database.rentDao().byId(501))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.LEASE))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.TENANT))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.RENT))
    }

    @Test
    fun `editar solo el nombre del inquilino envia PATCH sin end_date`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        val base = database.tenantDao().byLocalId("local-21")!!
        database.tenantDao().upsert(base.copy(reference = "REF-21", company = "ACME"))
        tenantRepository.update(
            "local-21",
            TenantDraft(
                reference = "REF-21",
                leaseId = 3,
                name = "Solo nombre",
                company = "ACME",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1500000.00")),
            ),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Solo nombre",
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val patch = takeRequest("PATCH", "/api/v1/tenants/21")
        val body = patch.bodyText()
        assertTrue(body.contains("\"name\":\"Solo nombre\""))
        assertFalse(body.contains("end_date"))
        assertFalse(body.contains("company"))
        assertFalse(body.contains("contacts"))
        assertFalse(body.contains("properties"))
        assertEquals(SyncStatus.SYNCED.wire, database.tenantDao().byLocalId("local-21")?.syncStatus)
    }

    @Test
    fun `limpiar campos opcionales del inquilino envia null explicito en el PATCH`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        val base = database.tenantDao().byLocalId("local-21")!!
        database.tenantDao().upsert(
            base.copy(
                reference = "REF-21",
                company = "ACME",
                manager = "Gerente",
                capital = "1000",
            ),
        )
        tenantRepository.update(
            "local-21",
            TenantDraft(
                reference = null,
                leaseId = 3,
                name = "Original",
                company = null,
                manager = null,
                capital = null,
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1500000.00")),
            ),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Original",
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val patch = takeRequest("PATCH", "/api/v1/tenants/21")
        val body = patch.bodyText()
        assertTrue(body.contains("\"company\":null"))
        assertTrue(body.contains("\"reference\":null"))
        assertTrue(body.contains("\"manager\":null"))
        assertTrue(body.contains("\"capital\":null"))
        assertFalse(body.contains("end_date"))
    }

    @Test
    fun `editar end_date del inquilino envia end_date en el PATCH`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21)
        tenantRepository.update(
            "local-21",
            TenantDraft(
                reference = "REF-21",
                leaseId = 3,
                name = "Original",
                beginDate = "2026-01-01",
                endDate = "2027-01-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1500000.00")),
            ),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Original",
                    endDate = "2027-01-31",
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val patch = takeRequest("PATCH", "/api/v1/tenants/21")
        assertTrue(patch.bodyText().contains("\"end_date\":\"2027-01-31\""))
    }

    @Test
    fun `create rechazado definitivamente con DELETE pendiente limpia todas las ops del local`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Rechazado", type = PropertyKind.GARAGE),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/properties")
        propertyRepository.delete(created.localId).getOrThrow()
        assertEquals(2, database.pendingSyncOpDao().allFifo().size)

        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("PROPERTY_NAME_EXISTS", "Ya existe una propiedad con ese nombre"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())

        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertTrue(database.propertyDao().all().isEmpty())
        takeRequest("POST", "/api/v1/properties")
        takeRequest("POST", "/api/v1/sync/pull")
        Unit
    }

    @Test
    fun `create de inquilino rechazado con DELETE pendiente limpia todas las ops del local`() = runBlocking {
        val created = tenantRepository.create(sampleTenantDraft(name = "Rechazado")).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/tenants")
        tenantRepository.delete(created.localId).getOrThrow()
        assertEquals(2, database.pendingSyncOpDao().allFifo().size)

        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("CONFLICT_PROPERTY_OCCUPIED", "La propiedad ya está ocupada"),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())

        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertTrue(database.tenantDao().all().isEmpty())
        takeRequest("POST", "/api/v1/tenants")
        takeRequest("POST", "/api/v1/sync/pull")
        Unit
    }

    @Test
    fun `create con fallo ambiguo y DELETE pendiente conserva ambas ops`() = runBlocking {
        val created = propertyRepository.create(
            PropertyDraft(name = "Ambigua", type = PropertyKind.GARAGE),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/properties")
        propertyRepository.delete(created.localId).getOrThrow()

        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(engine.sync())
        takeRequest("POST", "/api/v1/properties")

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(listOf("CREATE", "DELETE"), ops.map { it.operation })
        assertEquals(2, ops.first().retryCount)
    }

    @Test
    fun `cambio de sesion tras markDispatched aborta antes de llamar a la API`() = runBlocking {
        val base = database.pendingSyncOpDao()
        val hooked = object : PendingSyncOpDao by base {
            override suspend fun markDispatched(id: Long, dispatchedAt: Long, payloadJson: String): Int {
                val rows = base.markDispatched(id, dispatchedAt, payloadJson)
                tokens.advanceSession()
                return rows
            }
        }
        val hookedEngine = buildEngine(hooked)
        propertyRepository.create(
            PropertyDraft(name = "Abortada", type = PropertyKind.APARTMENT),
        ).getOrThrow()

        assertFalse(hookedEngine.sync())

        assertEquals(0, server.requestCount)
        assertEquals(1, database.pendingSyncOpDao().allFifo().size)
    }

    @Test
    fun `fallo terminal de PATCH en vuelo conserva la DELETE pendiente y la procesa`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "local-55",
                serverId = 55,
                name = "Original",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        propertyRepository.update(
            "local-55",
            PropertyDraft(name = "Editada", type = PropertyKind.OFFICE),
        ).getOrThrow()
        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        val deleteSeen = CountDownLatch(1)
        val deleteTarget = java.util.concurrent.atomic.AtomicReference<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/properties/55") && request.method == "PATCH" -> {
                        patchEntered.countDown()
                        if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el PATCH de propiedades")
                        }
                        MockResponse(
                            code = 409,
                            headers = jsonHeaders(),
                            body = errorJson("PROPERTY_NAME_EXISTS", "Ya existe una propiedad con ese nombre"),
                        )
                    }
                    target.startsWith("/api/v1/properties/55") && request.method == "DELETE" -> {
                        deleteTarget.set(target)
                        deleteSeen.countDown()
                        MockResponse(code = 204)
                    }
                    target == "/api/v1/sync/pull" && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        propertyRepository.delete("local-55").getOrThrow()
        assertNull(database.propertyDao().byLocalId("local-55"))
        assertTrue(database.pendingSyncOpDao().allFifo().any { it.operation == "DELETE" })
        releasePatch.countDown()

        assertFalse(syncJob.await())
        assertTrue(deleteSeen.await(5, TimeUnit.SECONDS))
        assertEquals("/api/v1/properties/55", deleteTarget.get())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `op borrada entre lectura y claim no llama al POST`() = runBlocking {
        val base = database.pendingSyncOpDao()
        val hooked = object : PendingSyncOpDao by base {
            override suspend fun nextOpAfter(afterId: Long): PendingSyncOpEntity? {
                val op = base.nextOpAfter(afterId)
                if (op != null && op.operation == "CREATE") base.deleteById(op.id)
                return op
            }
        }
        val hookedEngine = buildEngine(hooked)
        propertyRepository.create(
            PropertyDraft(name = "Fantasma", type = PropertyKind.APARTMENT),
        ).getOrThrow()
        val posts = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/api/v1/properties") && request.method == "POST" -> {
                    posts.incrementAndGet()
                    MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = propertyJson(id = 77, name = "Fantasma"),
                    )
                }
                request.target == "/api/v1/sync/pull" && request.method == "POST" -> emptyPage()
                else -> MockResponse(code = 404)
            }
        }

        assertFalse(hookedEngine.sync())

        assertEquals(0, posts.get())
    }

    @Test
    fun `pull compartido en vuelo no pisa una renovacion concurrente ni avanza su cursor`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21, name = "Original")
        val generation = syncState.generation()
        syncState.setLastSyncAt(SyncEntityType.PROPERTY, "2026-12-01T00:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-01T00:00:00Z", generation)
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-01T00:00:00Z", generation)
        val pullEntered = CountDownLatch(1)
        val releasePull = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> {
                        pullEntered.countDown()
                        if (!releasePull.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el pull compartido")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = syncPullJson(
                                serverTime = "2026-12-07T10:00:00Z",
                                propertiesJson = propertyJson(id = 201, name = "Servidor P"),
                                tenantsJson = tenantJson(
                                    id = 21,
                                    name = "Viejo snapshot",
                                    endDate = "2026-12-31",
                                    renewalCount = 0,
                                    contactsJson = "[]",
                                    propertiesJson = tenantProps(),
                                ),
                            ),
                        )
                    }
                    target.startsWith("/api/v1/tenants/21/renew") && request.method == "POST" -> MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = tenantJson(
                            id = 21,
                            name = "Renovado",
                            endDate = "2027-12-31",
                            renewalCount = 1,
                            contactsJson = "[]",
                            propertiesJson = tenantProps(),
                        ),
                    )
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(pullEntered.await(5, TimeUnit.SECONDS))
        val renewed = tenantRepository.renew("local-21").getOrThrow()
        assertEquals("Renovado", renewed.name)
        releasePull.countDown()
        assertTrue(syncJob.await())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Renovado", stored?.tenant?.name)
        assertEquals("2027-12-31", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
        assertEquals("2026-12-01T00:00:00Z", syncState.lastSyncAt(SyncEntityType.TENANT))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertEquals("2026-12-07T10:00:00Z", syncState.lastSyncAt(SyncEntityType.LEASE))
        assertNotNull(database.propertyDao().byServerId(201))
    }

    @Test
    fun `reintento de renew con respuesta vieja conserva nombre editado y extiende end_date una vez`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21, name = "Original")
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        assertTrue(tenantRepository.renew("local-21").isFailure)
        val firstKey = takeRequest("POST", "/api/v1/tenants/21/renew").headers["Idempotency-Key"]
        assertNotNull(firstKey)

        tenantRepository.update(
            "local-21",
            sampleTenantDraft(name = "Editado", endDate = "2026-12-31"),
        ).getOrThrow()
        val contacts = """[{"id":9,"name":"Contacto Principal","email":null,"phone1":null,"phone2":null}]"""
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Editado",
                    endDate = "2026-12-31",
                    renewalCount = 0,
                    contactsJson = contacts,
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()
        assertFalse(engine.sync())
        takeRequest("PATCH", "/api/v1/tenants/21")
        takeRequest("POST", "/api/v1/sync/pull")
        assertEquals("Editado", database.tenantDao().byLocalId("local-21")?.name)

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Original",
                    endDate = "2027-12-31",
                    renewalCount = 1,
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        tenantRepository.renew("local-21").getOrThrow()
        val retry = takeRequest("POST", "/api/v1/tenants/21/renew")
        assertEquals(firstKey, retry.headers["Idempotency-Key"])

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado", stored?.tenant?.name)
        assertEquals("2027-12-31", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
        assertEquals(listOf("Contacto Principal"), stored?.contacts?.map { it.name })
    }

    @Test
    fun `clearLocalData durante pull compartido descarta respuesta y el siguiente pull pide todo`() = runBlocking {
        val pullBodies = CopyOnWriteArrayList<String>()
        val pullCalls = AtomicInteger(0)
        val firstPullEntered = CountDownLatch(1)
        val releaseFirstPull = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                if (target.startsWith("/api/v1/sync/pull") && request.method == "POST") {
                    pullBodies += request.bodyText()
                    if (pullCalls.incrementAndGet() == 1) {
                        firstPullEntered.countDown()
                        if (!releaseFirstPull.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el pull compartido")
                        }
                        return MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = syncPullJson(
                                serverTime = "2026-12-07T10:00:00Z",
                                propertiesJson = propertyJson(id = 900, name = "Descartada"),
                            ),
                        )
                    }
                    return MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = syncPullJson(
                            serverTime = "2026-12-08T10:00:00Z",
                            propertiesJson = propertyJson(id = 901, name = "Siguiente"),
                        ),
                    )
                }
                return MockResponse(code = 404)
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(firstPullEntered.await(5, TimeUnit.SECONDS))
        RoomSessionLocalStore(database, tokens, syncState).clearLocalData()
        releaseFirstPull.countDown()
        assertFalse(syncJob.await())

        assertNull(database.propertyDao().byServerId(900))
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))

        assertFalse(engine.sync())
        assertEquals(2, pullBodies.size)
        assertFalse(pullBodies[1].contains("since"))
        assertNotNull(database.propertyDao().byServerId(901))
        assertEquals("2026-12-08T10:00:00Z", syncState.lastSyncAt(SyncEntityType.PROPERTY))
    }

    @Test
    fun `pull compartido rechaza respuesta si la generacion cambio durante el fetch`() = runBlocking {
        val pullEntered = CountDownLatch(1)
        val releasePull = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target.orEmpty().startsWith("/api/v1/sync/pull") && request.method == "POST") {
                    pullEntered.countDown()
                    if (!releasePull.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó el pull compartido")
                    }
                    return MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = syncPullJson(
                            serverTime = "2026-12-07T10:00:00Z",
                            propertiesJson = propertyJson(id = 902, name = "Generacion vieja"),
                        ),
                    )
                }
                return MockResponse(code = 404)
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(pullEntered.await(5, TimeUnit.SECONDS))
        syncState.resetForSession()
        releasePull.countDown()
        assertTrue(syncJob.await())

        assertNull(database.propertyDao().byServerId(902))
        assertNull(syncState.lastSyncAt(SyncEntityType.PROPERTY))
        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))
    }

    @Test
    fun `fallo de lectura de cursores devuelve reintento sin propagar la excepcion`() = runBlocking {
        val failing = object : SyncStateStorage by syncState {
            override suspend fun lastSyncAt(entityType: SyncEntityType): String? =
                throw IOException("lectura fallida")
        }
        val failingEngine = buildEngine(state = failing)

        assertTrue(failingEngine.sync())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `PATCH de inquilino sin cambios online aplica la respuesta completa`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21, name = "Original")
        tenantRepository.update(
            "local-21",
            sampleTenantDraft(name = "Editado", endDate = "2026-12-31"),
        ).getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Servidor",
                    endDate = "2027-06-30",
                    renewalCount = 3,
                    lastRenewedAt = "2026-12-10T00:00:00Z",
                    depositBalance = "5000.00",
                    depositsJson = "[]",
                    contactsJson = "[]",
                    propertiesJson = tenantProps(),
                ),
            ),
        )
        enqueuePullResponses()

        assertFalse(engine.sync())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Servidor", stored?.tenant?.name)
        assertEquals("2027-06-30", stored?.tenant?.endDate)
        assertEquals(3, stored?.tenant?.renewalCount)
        assertEquals("2026-12-10T00:00:00Z", stored?.tenant?.lastRenewedAt)
        assertEquals("5000.00", stored?.tenant?.depositBalance)
        assertTrue(stored?.deposits.orEmpty().isEmpty())
        assertEquals(0L, database.localMetaDao().current(LocalMetaKeys.TENANT_RENEWAL_EPOCH))
    }

    @Test
    fun `renovacion completada durante PATCH solo-nombre preserva campos de renovacion locales`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/tenants/21/renew" && request.method == "POST" -> {
                        renewEntered.countDown()
                        if (!releaseRenew.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el renew")
                        }
                        MockResponse(
                            code = 200,
                            headers = renewHeaders(false),
                            body = tenantJson(
                                id = 21,
                                name = "Solo nombre",
                                endDate = "2027-12-31",
                                renewalCount = 1,
                                lastRenewedAt = "2026-12-16T10:00:00Z",
                                contactsJson = "[]",
                                propertiesJson = tenantProps(),
                            ),
                        )
                    }
                    target == "/api/v1/tenants/21" && request.method == "PATCH" -> {
                        patchEntered.countDown()
                        if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el PATCH")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = tenantJson(
                                id = 21,
                                name = "Solo nombre",
                                endDate = "2026-12-31",
                                renewalCount = 0,
                                lastRenewedAt = null,
                                contactsJson = "[]",
                                propertiesJson = tenantProps(),
                            ),
                        )
                    }
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val renewJob = async(Dispatchers.IO) { tenantRepository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.update(
            "local-21",
            sampleTenantDraft(name = "Solo nombre", endDate = "2026-12-31"),
        ).getOrThrow()
        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        releaseRenew.countDown()
        assertTrue(renewJob.await().isSuccess)
        releasePatch.countDown()
        assertFalse(syncJob.await())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Solo nombre", stored?.tenant?.name)
        assertEquals("2027-12-31", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
        assertEquals("2026-12-16T10:00:00Z", stored?.tenant?.lastRenewedAt)
        assertEquals(SyncStatus.SYNCED.wire, stored?.tenant?.syncStatus)
    }

    @Test
    fun `PATCH que cambia end_date durante una renovacion aplica la end_date de la respuesta`() = runBlocking {
        seedSyncedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
        val patchEntered = CountDownLatch(1)
        val releasePatch = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/tenants/21/renew" && request.method == "POST" -> {
                        renewEntered.countDown()
                        if (!releaseRenew.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el renew")
                        }
                        MockResponse(
                            code = 200,
                            headers = renewHeaders(false),
                            body = tenantJson(
                                id = 21,
                                name = "Editado",
                                endDate = "2027-12-31",
                                renewalCount = 1,
                                lastRenewedAt = "2026-12-16T10:00:00Z",
                                contactsJson = "[]",
                                propertiesJson = tenantProps(),
                            ),
                        )
                    }
                    target == "/api/v1/tenants/21" && request.method == "PATCH" -> {
                        patchEntered.countDown()
                        if (!releasePatch.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el PATCH")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = tenantJson(
                                id = 21,
                                name = "Editado",
                                endDate = "2028-06-30",
                                renewalCount = 0,
                                lastRenewedAt = null,
                                contactsJson = "[]",
                                propertiesJson = tenantProps(),
                            ),
                        )
                    }
                    target.startsWith("/api/v1/sync/pull") && request.method == "POST" -> emptyPage()
                    else -> MockResponse(code = 404)
                }
            }
        }

        val renewJob = async(Dispatchers.IO) { tenantRepository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        tenantRepository.update(
            "local-21",
            sampleTenantDraft(name = "Editado", endDate = "2028-06-30"),
        ).getOrThrow()
        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(patchEntered.await(5, TimeUnit.SECONDS))
        releaseRenew.countDown()
        assertTrue(renewJob.await().isSuccess)
        releasePatch.countDown()
        assertFalse(syncJob.await())

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado", stored?.tenant?.name)
        assertEquals("2028-06-30", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
        assertEquals("2026-12-16T10:00:00Z", stored?.tenant?.lastRenewedAt)
    }

    @Test
    fun `sync pull actualiza PropertyEntity status desde el servidor incluso con edicion pendiente`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-10",
                serverId = 10,
                name = "Depto 10",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-11",
                serverId = 11,
                name = "Depto 11 pendiente",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.PENDING_UPDATE.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )

        enqueuePullResponses(
            propertyItems = """
                {
                  "id": 10,
                  "name": "Depto 10",
                  "type": "apartment",
                  "status": "occupied",
                  "created_at": "2026-12-01T10:00:00Z",
                  "updated_at": "2026-12-02T10:00:00Z"
                },
                {
                  "id": 11,
                  "name": "Depto 11 servidor",
                  "type": "apartment",
                  "status": "occupied",
                  "created_at": "2026-12-01T10:00:00Z",
                  "updated_at": "2026-12-02T10:00:00Z"
                }
            """.trimIndent(),
        )

        assertFalse(engine.sync())

        assertEquals("occupied", database.propertyDao().byServerId(10)?.status)
        val pendingProp = database.propertyDao().byServerId(11)
        assertEquals("occupied", pendingProp?.status)
        assertEquals("Depto 11 pendiente", pendingProp?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, pendingProp?.syncStatus)
    }

    @Test
    fun `sync exitoso refresca el cache del dashboard con summary todos y actividad del anio`() = runBlocking {
        val year = LocalDate.now(ZoneOffset.UTC).year
        val months = (1..12).joinToString(",") { activityMonthJson(month = it) }
        enqueuePullResponses()
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = dashboardSummaryJson()))
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = todosJson(
                    todoJson("setup_contract", "Crear una plantilla de contrato", completed = false),
                ),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = dashboardActivityJson(
                    year = year,
                    tenantsJson = activityTenantJson(monthsJson = months),
                ),
            ),
        )
        val dashboardRepository = DefaultDashboardRepository(
            api = api,
            db = database,
            dao = database.dashboardDao(),
            pendingSyncOpDao = database.pendingSyncOpDao(),
            json = testJson,
            syncState = syncState,
            sessionTokens = tokens,
        )
        val engineWithDashboard = buildEngine(dashboardRepository = dashboardRepository)

        assertFalse(engineWithDashboard.sync())

        takeRequest("POST", "/api/v1/sync/pull")
        takeRequest("GET", "/api/v1/dashboard/summary")
        takeRequest("GET", "/api/v1/todos")
        takeRequest("GET", "/api/v1/dashboard/activity/$year")
        assertNotNull(database.dashboardDao().summary())
        assertNotNull(database.dashboardDao().todos())
        assertNotNull(database.dashboardDao().activity(year))
        assertEquals("66.67", dashboardRepository.observeSummary().first()?.properties?.occupancyRate)
        assertEquals("setup_contract", dashboardRepository.observeTodos().first().single().key)
        assertEquals(year, dashboardRepository.observeActivity(year).first()?.year)
        assertEquals(12, dashboardRepository.observeActivity(year).first()?.tenants?.single()?.months?.size)
    }

    @Test
    fun `pull aplica templates y documents nuevos y removed ids en Room`() = runBlocking {
        database.templateDao().upsertAll(
            listOf(
                TemplateEntity(
                    id = 1,
                    realmId = 10,
                    name = "Vieja",
                    kind = "text",
                    text = "Texto viejo",
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
                TemplateEntity(
                    id = 2,
                    realmId = 10,
                    name = "Remover",
                    kind = "text",
                    text = "Se va",
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
            ),
        )
        database.documentDao().upsert(
            DocumentEntity(
                id = 3,
                realmId = 10,
                tenantId = 21,
                name = "Remover.pdf",
                kind = "file",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.documentDao().upsert(
            DocumentEntity(
                id = 4,
                realmId = 10,
                tenantId = 21,
                name = "Viejo.pdf",
                kind = "file",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    templatesJson = listOf(
                        templateJson(id = 1, name = "Actualizada", text = "Nuevo texto"),
                        templateJson(id = 7, name = "Nueva", kind = "file_descriptor", text = null),
                        templateJson(id = 8, name = "Otra", text = "Cuerpo"),
                    ).joinToString(","),
                    documentsJson = listOf(
                        documentJson(id = 4, name = "Actualizado.pdf"),
                        documentJson(id = 9, name = "Doc Nuevo.pdf"),
                        documentJson(id = 10, name = "Doc Dos.pdf"),
                    ).joinToString(","),
                    removedTemplateIds = listOf(2),
                    removedDocumentIds = listOf(3),
                ),
            ),
        )

        assertFalse(engine.sync())

        takeRequest("POST", "/api/v1/sync/pull")
        val templates = database.templateDao().all()
        assertEquals(listOf(1, 7, 8), templates.map { it.id }.sorted())
        assertEquals("Actualizada", templates.first { it.id == 1 }.name)
        assertEquals("Nuevo texto", templates.first { it.id == 1 }.text)
        assertEquals("Nueva", templates.first { it.id == 7 }.name)
        assertEquals("file_descriptor", templates.first { it.id == 7 }.kind)
        assertEquals("Otra", templates.first { it.id == 8 }.name)
        assertNull(templates.firstOrNull { it.id == 2 })

        val documents = database.documentDao().all()
        assertEquals(listOf(4, 9, 10), documents.map { it.id }.sorted())
        assertEquals("Actualizado.pdf", documents.first { it.id == 4 }.name)
        assertEquals("Doc Nuevo.pdf", documents.first { it.id == 9 }.name)
        assertEquals("Doc Dos.pdf", documents.first { it.id == 10 }.name)
        assertNull(documents.firstOrNull { it.id == 3 })
        assertNull(database.documentDao().byId(3))
    }

    @Test
    fun `respuesta de pull tras logout no repuebla templates ni documents`() = runBlocking {
        val pullEntered = CountDownLatch(1)
        val releasePull = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/sync/pull" && request.method == "POST" -> {
                        pullEntered.countDown()
                        if (!releasePull.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el pull")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = syncPullJson(
                                templatesJson = templateJson(id = 7, name = "Privada"),
                                documentsJson = documentJson(id = 9, name = "Privado.pdf"),
                            ),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val syncJob = async(Dispatchers.IO) { engine.sync() }
        assertTrue(pullEntered.await(5, TimeUnit.SECONDS))
        RoomSessionLocalStore(database, tokens, syncState).clearLocalData()
        releasePull.countDown()
        assertFalse(syncJob.await())

        assertTrue(database.templateDao().all().isEmpty())
        assertTrue(database.documentDao().all().isEmpty())
        assertTrue(database.templateDao().all().none { it.id == 7 })
        assertNull(database.documentDao().byId(9))
    }
}
