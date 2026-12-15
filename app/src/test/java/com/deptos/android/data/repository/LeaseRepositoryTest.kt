package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LeaseEntity
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.testJson
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
    fun `crear y editar plantilla offline encola operacion y mantiene decimales string`() = runBlocking {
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
        assertTrue(ops.single().payloadJson.contains("\"number_of_terms\":24"))
        assertTrue(ops.single().payloadJson.contains("\"active\":false"))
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
    fun `pull delta de plantillas envia updated_since y mapea server_id`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.LEASE, "2026-12-01T00:00:00Z")
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """{"items":[${leaseJson()}],"total":1,"limit":200,"offset":0}""",
            ),
        )

        repository.pullDelta().getOrThrow()

        val request = server.takeRequest()
        assertTrue(request.target.orEmpty().startsWith("/api/v1/leases?"))
        assertTrue(request.target.orEmpty().contains("updated_since=2026-12-01"))

        val stored = database.leaseDao().byServerId(3)
        assertNotNull(stored)
        assertEquals("Mensual 12", stored?.name)
        assertEquals(12, stored?.numberOfTerms)
        assertEquals("months", stored?.timeRange)
        assertEquals(SyncStatus.SYNCED.wire, stored?.syncStatus)
        assertNotNull(UUID.fromString(stored?.localId))
        assertEquals("2026-12-03T12:00:00Z", syncState.lastSyncAt(SyncEntityType.LEASE))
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
        )

        val result = failing.create(
            LeaseDraft(name = "Sin cola", numberOfTerms = 12, timeRange = LeaseTimeRange.MONTHS),
        )

        assertTrue(result.isFailure)
        assertNull(database.leaseDao().all().firstOrNull())
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }
}

private class FailingLeaseSyncOpDao(
    private val delegate: PendingSyncOpDao,
) : PendingSyncOpDao by delegate {
    override suspend fun insert(op: PendingSyncOpEntity): Long = throw IOException("falla la cola")
}
