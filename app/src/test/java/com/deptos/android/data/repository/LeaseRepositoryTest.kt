package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.LeaseEntity
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deleteCheckJson
import com.deptos.android.testing.deptosApi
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
class LeaseRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultLeaseRepository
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
        repository = DefaultLeaseRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.leaseDao(),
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

    private fun leaseJson(
        id: Int = 3,
        name: String = "Mensual 12",
        numberOfTerms: Int = 12,
        timeRange: String = "months",
        active: Boolean = true,
        autoRenew: Boolean = false,
        updatedAt: String = "2026-12-03T12:00:00Z",
    ): String = """
        {
          "id": $id,
          "name": "$name",
          "description": "Contrato estándar",
          "number_of_terms": $numberOfTerms,
          "time_range": "$timeRange",
          "active": $active,
          "auto_renew": $autoRenew,
          "created_at": "2026-12-01T10:00:00Z",
          "updated_at": "$updatedAt"
        }
    """.trimIndent()

    @Test
    fun `editar una plantilla antes de despachar el CREATE reemplaza el payload en el lugar`() = runBlocking {
        val created = repository.create(
            LeaseDraft(
                name = "Mensual 12",
                numberOfTerms = 12,
                timeRange = LeaseTimeRange.MONTHS,
                active = true,
                autoRenew = true,
            ),
        ).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, created.syncStatus)
        assertNull(created.serverId)
        assertEquals(1, trigger.calls)
        val createOp = database.pendingSyncOpDao().allFifo().single()
        assertEquals("CREATE", createOp.operation)
        assertEquals("LEASE", createOp.entityType)
        assertNotNull(UUID.fromString(createOp.idempotencyKey))
        assertTrue(createOp.payloadJson.contains("\"number_of_terms\":12"))
        assertTrue(createOp.payloadJson.contains("\"time_range\":\"months\""))
        assertTrue(createOp.payloadJson.contains("\"auto_renew\":true"))

        val edited = repository.update(
            created.localId,
            LeaseDraft(
                name = "Mensual 24",
                numberOfTerms = 24,
                timeRange = LeaseTimeRange.MONTHS,
                active = false,
                autoRenew = false,
            ),
        ).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, edited.syncStatus)
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertNull(ops[0].dispatchedAt)
        assertEquals("CREATE", ops[0].operation)
        assertTrue(ops[0].payloadJson.contains("\"number_of_terms\":24"))
        assertTrue(ops[0].payloadJson.contains("\"active\":false"))
    }

    @Test
    fun `editar una plantilla con CREATE despachado conserva el original y encola UPDATE detras`() = runBlocking {
        val created = repository.create(
            LeaseDraft(
                name = "Mensual 12",
                numberOfTerms = 12,
                timeRange = LeaseTimeRange.MONTHS,
            ),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 77L)

        repository.update(
            created.localId,
            LeaseDraft(
                name = "Mensual 24",
                numberOfTerms = 24,
                timeRange = LeaseTimeRange.YEARS,
            ),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(2, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertEquals(createOp.payloadJson, ops[0].payloadJson)
        assertEquals("UPDATE", ops[1].operation)
        assertTrue(ops[1].idempotencyKey != createOp.idempotencyKey)
        assertTrue(ops[1].payloadJson.contains("\"number_of_terms\":24"))
    }

    @Test
    fun `editar plantilla sincronizada pasa a PENDING_UPDATE y se filtra por activas`() = runBlocking {
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-3",
                serverId = 3,
                name = "Mensual",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        repository.update(
            "lease-3",
            LeaseDraft(
                name = "Anual",
                numberOfTerms = 1,
                timeRange = LeaseTimeRange.YEARS,
                active = true,
                autoRenew = true,
            ),
        ).getOrThrow()

        val stored = database.leaseDao().byLocalId("lease-3")
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.syncStatus)
        assertEquals(3, stored?.serverId)
        val op = database.pendingSyncOpDao().allFifo().single()
        assertEquals("UPDATE", op.operation)

        assertEquals(1, repository.observeLeases(activeOnly = true).first().size)
        assertEquals(0, repository.observeLeases(activeOnly = false).first().size)
    }

    @Test
    fun `pull sync de plantillas envia since, aplica borrados remotos y preserva pendientes`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-01T00:00:00Z", syncState.generation())
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-8",
                serverId = 8,
                name = "Borrar",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-9",
                serverId = 9,
                name = "Pendiente",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.PENDING_UPDATE.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-04T08:15:00Z",
                    leasesJson = leaseJson(),
                    removedLeaseIds = listOf(8, 9),
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/sync/pull", request.target)
        assertTrue(request.bodyText().contains("\"since\":\"2026-12-01T00:00:00Z\""))

        val stored = database.leaseDao().byServerId(3)
        assertNotNull(stored)
        assertEquals("Mensual 12", stored?.name)
        assertEquals(12, stored?.numberOfTerms)
        assertEquals("months", stored?.timeRange)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertNotNull(UUID.fromString(stored?.localId))
        assertNull(database.leaseDao().byServerId(8))
        assertNotNull(database.leaseDao().byServerId(9))
        assertEquals("2026-12-04T08:15:00Z", syncState.lastSyncAt(SyncEntityType.LEASE))
    }

    @Test
    fun `pull no resucita una plantilla con DELETE pendiente`() = runBlocking {
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-3",
                serverId = 3,
                name = "Borrar",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        repository.delete("lease-3").getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(leasesJson = leaseJson(id = 3), removedLeaseIds = listOf(3)),
            ),
        )

        repository.pullDelta().getOrThrow()

        assertNull(database.leaseDao().byServerId(3))
        assertEquals("DELETE", database.pendingSyncOpDao().allFifo().single().operation)
    }

    @Test
    fun `pull no pisa una edicion local concurrente`() = runBlocking {
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-3",
                serverId = 3,
                name = "Original",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        val lookupDone = CountDownLatch(1)
        val releaseLookup = CountDownLatch(1)
        val hookedDao = object : LeaseDao by database.leaseDao() {
            override suspend fun byServerId(serverId: Int): LeaseEntity? {
                val existing = database.leaseDao().byServerId(serverId)
                if (serverId == 3) {
                    lookupDone.countDown()
                    releaseLookup.await(5, TimeUnit.SECONDS)
                }
                return existing
            }
        }
        val concurrent = DefaultLeaseRepository(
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
                body = syncPullJson(leasesJson = leaseJson(id = 3, name = "Servidor")),
            ),
        )

        val pull = async(Dispatchers.IO) { concurrent.pullDelta().getOrThrow() }
        assertTrue(lookupDone.await(5, TimeUnit.SECONDS))
        val localEdit = async(Dispatchers.IO) {
            database.withTransaction {
                val current = database.leaseDao().byServerId(3)!!
                database.leaseDao().upsert(
                    current.copy(name = "Edit local", syncStatus = SyncStatus.PENDING_UPDATE.wire),
                )
            }
        }
        delay(300)
        releaseLookup.countDown()
        pull.await()
        localEdit.await()

        val stored = database.leaseDao().byServerId(3)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.syncStatus)
        assertEquals("Edit local", stored?.name)
    }

    @Test
    fun `si falla encolar la operacion la plantilla local no queda persistida`() = runBlocking {
        val failing = DefaultLeaseRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.leaseDao(),
            opDao = FailingLeaseSyncOpDao(database.pendingSyncOpDao()),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            sessionTokens = tokens,
        )

        val result = failing.create(
            LeaseDraft(name = "Sin cola", numberOfTerms = 12, timeRange = LeaseTimeRange.MONTHS),
        )

        assertTrue(result.isFailure)
        assertNull(database.leaseDao().all().firstOrNull())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `borrar con CREATE despachado conserva el CREATE y encola DELETE con server_id nulo`() = runBlocking {
        val created = repository.create(
            LeaseDraft(name = "En vuelo", numberOfTerms = 12, timeRange = LeaseTimeRange.MONTHS),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 88L)

        repository.delete(created.localId).getOrThrow()

        assertNull(database.leaseDao().byLocalId(created.localId))
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(2, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertEquals("DELETE", ops[1].operation)
        assertNull(ops[1].serverId)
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
                        throw AssertionError("No se liberó el pull de plantillas")
                    }
                    return MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = syncPullJson(serverTime = "2026-12-09T11:00:00Z"),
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

        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
    }

    @Test
    fun `applyPull procesa plantillas, borrados remotos y avanza el cursor`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-01T00:00:00Z", syncState.generation())
        database.leaseDao().upsert(
            LeaseEntity(
                localId = "lease-8",
                serverId = 8,
                name = "Borrar",
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
        val response = SyncPullResponseDto(
            serverTime = "2026-12-04T08:15:00Z",
            leases = listOf(
                LeaseDto(
                    id = 3,
                    name = "Mensual 12",
                    numberOfTerms = 12,
                    timeRange = "months",
                ),
            ),
            removedLeaseIds = listOf(8),
        )

        repository.applyPull(response, tokens.sessionId).getOrThrow()

        assertNull(database.leaseDao().byServerId(8))
        assertNotNull(database.leaseDao().byServerId(3))
        assertEquals("2026-12-04T08:15:00Z", syncState.lastSyncAt(SyncEntityType.LEASE))
    }

    @Test
    fun `applyPull con sesion cambiada no escribe ni avanza el cursor`() = runBlocking {
        val sessionId = tokens.sessionId
        tokens.advanceSession()
        val response = SyncPullResponseDto(
            serverTime = "2026-12-08T08:15:00Z",
            leases = listOf(
                LeaseDto(
                    id = 4,
                    name = "Anual",
                    numberOfTerms = 12,
                    timeRange = "months",
                ),
            ),
        )

        val result = repository.applyPull(response, sessionId)

        assertTrue(result.isFailure)
        assertNull(database.leaseDao().byServerId(4))
        assertNull(syncState.lastSyncAt(SyncEntityType.LEASE))
    }

    @Test
    fun `deleteCheck consulta dependencias de la plantilla`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = deleteCheckJson(
                    resource = "lease",
                    id = 7,
                    name = "Anual",
                    blocked = true,
                    reason = "La plantilla de contrato está asignada a un inquilino.",
                    countsJson = "{\"tenants_total\":2,\"active_tenants\":1,\"terminated_tenants\":1}",
                ),
            ),
        )

        val check = repository.deleteCheck(7).getOrThrow()

        assertEquals("lease", check.resource)
        assertTrue(check.blocked)
        assertEquals("La plantilla de contrato está asignada a un inquilino.", check.reason)
        assertEquals(2, check.counts["tenants_total"])
        assertEquals(1, check.counts["active_tenants"])
        assertEquals(1, check.counts["terminated_tenants"])
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/leases/7/delete-check", request.target)
    }

    @Test
    fun `duplicateWarning detecta nombre repetido y create lo propaga`() = runBlocking {
        val first = repository.create(
            LeaseDraft(name = "Mensual 12", numberOfTerms = 12, timeRange = LeaseTimeRange.MONTHS),
        ).getOrThrow()
        assertNull(first.duplicateWarning)

        val second = repository.create(
            LeaseDraft(name = " mensual 12 ", numberOfTerms = 6, timeRange = LeaseTimeRange.MONTHS),
        ).getOrThrow()

        val warning = second.duplicateWarning
        assertNotNull(warning)
        assertEquals(listOf("name"), warning?.fields)
        assertEquals(first.name, warning?.matches?.single()?.name)
        assertEquals("", warning?.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `duplicateWarning al editar excluye el propio plan`() = runBlocking {
        val created = repository.create(
            LeaseDraft(name = "Mensual 12", numberOfTerms = 12, timeRange = LeaseTimeRange.MONTHS),
        ).getOrThrow()

        val updated = repository.update(
            created.localId,
            LeaseDraft(name = "Mensual 12", numberOfTerms = 24, timeRange = LeaseTimeRange.MONTHS),
        ).getOrThrow()

        assertNull(updated.duplicateWarning)
    }
}

private class FailingLeaseSyncOpDao(
    private val delegate: PendingSyncOpDao,
) : PendingSyncOpDao by delegate {
    override suspend fun insert(op: PendingSyncOpEntity): Long = throw IOException("falla la cola")
}
