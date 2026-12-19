package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.datastore.RenewalBaseline
import com.deptos.android.core.datastore.RenewalRecord
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.local.RentEntity
import com.deptos.android.data.local.SecurityDepositEntity
import com.deptos.android.data.local.TenantContactEntity
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.local.TenantEntity
import com.deptos.android.data.local.TenantPropertyEntity
import com.deptos.android.data.local.TenantWithChildren
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.domain.model.Expense
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantPropertyDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.RecordingSyncTrigger
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deleteCheckJson
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.renewHeaders
import com.deptos.android.testing.syncPullJson
import com.deptos.android.testing.tenantJson
import com.deptos.android.testing.tenantTerminationJson
import com.deptos.android.testing.testJson
import java.io.IOException
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
class TenantRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultTenantRepository
    private val trigger = RecordingSyncTrigger()
    private val syncState = MemorySyncStateStorage()
    private val tokens = SessionTokens()
    private val networkMonitor = FakeNetworkMonitor(initialOnline = true)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultTenantRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.tenantDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )
    }

    private fun repositoryWith(
        state: SyncStateStorage,
        sessionTokens: SessionTokens = tokens,
    ): DefaultTenantRepository = DefaultTenantRepository(
        api = deptosApi(server.url("/")),
        db = database,
        dao = database.tenantDao(),
        opDao = database.pendingSyncOpDao(),
        syncState = state,
        syncTrigger = trigger,
        json = testJson,
        networkMonitor = networkMonitor,
        sessionTokens = sessionTokens,
    )

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun seedTenant(
        localId: String,
        serverId: Int?,
        name: String = "Inquilino",
        syncStatus: String = SyncStatus.SYNCED.wire,
        contacts: List<TenantContactEntity> = emptyList(),
        properties: List<TenantPropertyEntity> = emptyList(),
        deposits: List<SecurityDepositEntity> = emptyList(),
    ) = runBlocking {
        database.tenantDao().replaceWithChildren(
            entity = TenantEntity(
                localId = localId,
                serverId = serverId,
                reference = "REF",
                leaseId = 3,
                name = name,
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                status = TenantStatus.ACTIVE.wire,
                depositBalance = "0.00",
                syncStatus = syncStatus,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
            contacts = contacts,
            properties = properties,
            deposits = deposits,
        )
    }

    @Test
    fun `crear offline guarda padre e hijos en Room encola CREATE y programa sync`() = runBlocking {
        val draft = TenantDraft(
            reference = "REF-1",
            leaseId = 3,
            name = "Inquilino Centro",
            isCompany = true,
            company = "Empresa SA",
            beginDate = "2026-01-01",
            endDate = "2026-12-31",
            isVat = true,
            vatRatio = "10.00",
            discount = "50000.00",
            expectedSecurityDeposit = "1500000.00",
            contacts = listOf(
                TenantContactDraft(name = "Contacto Uno", email = "uno@deptos.test", phone1 = "0981"),
            ),
            properties = listOf(
                TenantPropertyDraft(
                    propertyId = 5,
                    rent = "1500000.00",
                    expenses = listOf(Expense(title = "Expensas", amount = "100000.00")),
                    entryDate = "2026-01-01",
                ),
            ),
        )

        val created = repository.create(draft).getOrThrow()

        assertEquals(SyncStatus.PENDING_CREATE, created.syncStatus)
        assertNull(created.serverId)
        assertEquals(1, created.contacts.size)
        assertEquals(1, created.properties.size)
        assertEquals("100000.00", created.properties.single().expenses.single().amount)
        assertEquals(1, trigger.calls)
        assertEquals(0, server.requestCount)

        val stored = database.tenantDao().fullByLocalId(created.localId)
        assertNotNull(stored)
        assertEquals(SyncStatus.PENDING_CREATE.wire, stored?.tenant?.syncStatus)
        assertEquals(1, stored?.contacts?.size)
        assertEquals(1, stored?.properties?.size)
        assertTrue(stored!!.properties.single().expensesJson.contains("Expensas"))

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("TENANT", ops.single().entityType)
        assertEquals("CREATE", ops.single().operation)
        assertEquals(created.localId, ops.single().localId)
        assertNotNull(UUID.fromString(ops.single().idempotencyKey))
        assertTrue(ops.single().payloadJson.contains("\"lease_id\":3"))
        assertTrue(ops.single().payloadJson.contains("\"property_id\":5"))
        assertTrue(ops.single().payloadJson.contains("\"name\":\"Contacto Uno\""))
        assertTrue(ops.single().payloadJson.contains("\"expected_security_deposit\":\"1500000.00\""))
    }

    @Test
    fun `editar offline reemplaza contactos y propiedades y mantiene una sola operacion`() = runBlocking {
        seedTenant(
            localId = "local-5",
            serverId = 5,
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-5", name = "Viejo")),
        )

        val first = repository.update(
            "local-5",
            TenantDraft(
                leaseId = 4,
                name = "Renombrado",
                beginDate = "2026-02-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Nuevo")),
                properties = listOf(TenantPropertyDraft(propertyId = 7, rent = "2000.00")),
            ),
        ).getOrThrow()

        assertEquals(SyncStatus.PENDING_UPDATE, first.syncStatus)
        assertEquals(5, first.serverId)
        assertEquals(listOf("Nuevo"), first.contacts.map { it.name })
        assertEquals(listOf(7), first.properties.map { it.propertyId })
        val firstOp = database.pendingSyncOpDao().allFifo().single()

        repository.update(
            "local-5",
            TenantDraft(
                leaseId = 4,
                name = "Renombrado 2",
                beginDate = "2026-02-01",
                endDate = "2026-12-31",
                contacts = emptyList(),
                properties = listOf(TenantPropertyDraft(propertyId = 8, rent = "2500.50")),
            ),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("UPDATE", ops.single().operation)
        assertTrue(ops.single().id != firstOp.id)
        assertEquals(firstOp.idempotencyKey, ops.single().idempotencyKey)
        assertTrue(ops.single().payloadJson.contains("Renombrado 2"))
        assertTrue(ops.single().payloadJson.contains("\"property_id\":8"))
        val stored = database.tenantDao().fullByLocalId("local-5")
        assertTrue(stored!!.contacts.isEmpty())
        assertEquals(listOf(8), stored.properties.map { it.propertyId })
        assertEquals("PENDING_UPDATE", stored.tenant.syncStatus)
    }

    @Test
    fun `borrar sincronizado encola DELETE con snapshot de hijos y borrar pendiente lo elimina local`() = runBlocking {
        seedTenant(
            localId = "local-8",
            serverId = 8,
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-8", name = "Contacto")),
            properties = listOf(
                TenantPropertyEntity(tenantLocalId = "local-8", propertyId = 5, rent = "1000.00"),
            ),
        )

        repository.delete("local-8").getOrThrow()

        assertNull(database.tenantDao().byLocalId("local-8"))
        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("DELETE", ops.single().operation)
        assertTrue(ops.single().payloadJson.contains("\"id\":8"))
        assertTrue(ops.single().payloadJson.contains("\"contacts\":["))

        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Sin sync",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        repository.delete(created.localId).getOrThrow()

        val remaining = database.pendingSyncOpDao().allFifo()
        assertEquals(1, remaining.size)
        assertEquals("DELETE", remaining.single().operation)
    }

    @Test
    fun `pull sync usa since reemplaza hijos, aplica borrados remotos y preserva pendientes`() = runBlocking {
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-01T00:00:00Z", syncState.generation())
        seedTenant(
            localId = "local-22",
            serverId = 22,
            name = "Viejo",
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-22", name = "Viejo contacto")),
        )
        seedTenant(
            localId = "local-33",
            serverId = 33,
            name = "Local pendiente",
            syncStatus = SyncStatus.PENDING_UPDATE.wire,
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-33", name = "Pendiente")),
        )
        seedTenant(
            localId = "local-44",
            serverId = 44,
            name = "Borrar remoto",
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-44", name = "Hijo")),
        )
        val twoContacts =
            """[{"id":1,"name":"Contacto A","email":null,"phone1":null,"phone2":null},{"id":2,"name":"Contacto B","email":null,"phone1":null,"phone2":null}]"""
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-03T09:00:00Z",
                    tenantsJson = tenantJson(
                        id = 22,
                        name = "Servidor 22",
                        contactsJson = twoContacts,
                        propertiesJson = """[{"id":5,"property_id":9,"rent":"2000.00","expenses":[],"entry_date":null,"exit_date":null}]""",
                    ) + "," +
                        tenantJson(id = 33, name = "Servidor 33", contactsJson = "[]") + "," +
                        tenantJson(id = 11, name = "Nuevo servidor"),
                    removedTenantIds = listOf(33, 44),
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/sync/pull", request.target)
        assertTrue(request.bodyText().contains("\"since\":\"2026-12-01T00:00:00Z\""))

        val updated = database.tenantDao().fullByLocalId("local-22")
        assertEquals("Servidor 22", updated?.tenant?.name)
        assertEquals(listOf("Contacto A", "Contacto B"), updated?.contacts?.map { it.name })
        assertEquals(listOf(9), updated?.properties?.map { it.propertyId })
        assertEquals(SyncStatus.SYNCED.wire, updated?.tenant?.syncStatus)

        val pending = database.tenantDao().fullByLocalId("local-33")
        assertEquals("Local pendiente", pending?.tenant?.name)
        assertEquals(listOf("Pendiente"), pending?.contacts?.map { it.name })
        assertEquals(SyncStatus.PENDING_UPDATE.wire, pending?.tenant?.syncStatus)
        assertNull(database.tenantDao().byLocalId("local-44"))
        assertTrue(database.tenantDao().contactsFor("local-44").isEmpty())

        val pulled = database.tenantDao().byServerId(11)
        assertNotNull(pulled)
        assertEquals("Nuevo servidor", pulled?.name)
        assertNotNull(UUID.fromString(pulled?.localId))
        assertEquals("local-22", repository.findLocalIdByServerId(22))
        assertEquals("2026-12-03T09:00:00Z", syncState.lastSyncAt(SyncEntityType.TENANT))
    }

    @Test
    fun `pull no resucita un inquilino con DELETE pendiente`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Borrar")
        repository.delete("local-21").getOrThrow()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    tenantsJson = tenantJson(id = 21, name = "Borrar"),
                ),
            ),
        )

        repository.pullDelta().getOrThrow()

        assertNull(database.tenantDao().byServerId(21))
        assertEquals("DELETE", database.pendingSyncOpDao().allFifo().single().operation)
    }

    @Test
    fun `editar inquilino con CREATE pendiente sin despachar reemplaza el payload en el lugar`() = runBlocking {
        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Original",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()

        repository.update(
            created.localId,
            TenantDraft(
                leaseId = 3,
                name = "Editado",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Contacto Nuevo")),
                properties = listOf(TenantPropertyDraft(propertyId = 7, rent = "200.00")),
            ),
        ).getOrThrow()

        val ops = database.pendingSyncOpDao().allFifo()
        assertEquals(1, ops.size)
        assertEquals("CREATE", ops[0].operation)
        assertEquals(createOp.id, ops[0].id)
        assertEquals(createOp.idempotencyKey, ops[0].idempotencyKey)
        assertNull(ops[0].dispatchedAt)
        assertTrue(ops[0].payloadJson.contains("Editado"))
        assertTrue(ops[0].payloadJson.contains("\"property_id\":7"))
        val stored = database.tenantDao().fullByLocalId(created.localId)
        assertEquals(SyncStatus.PENDING_CREATE.wire, stored?.tenant?.syncStatus)
        assertEquals(listOf("Contacto Nuevo"), stored?.contacts?.map { it.name })
    }

    @Test
    fun `editar inquilino con CREATE despachado conserva el CREATE original y encola UPDATE`() = runBlocking {
        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Original",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 321L)

        repository.update(
            created.localId,
            TenantDraft(
                leaseId = 3,
                name = "Editado",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Contacto Nuevo")),
                properties = listOf(TenantPropertyDraft(propertyId = 7, rent = "200.00")),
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
        assertTrue(ops[1].payloadJson.contains("Editado"))
        assertTrue(ops[1].payloadJson.contains("\"property_id\":7"))
        val stored = database.tenantDao().fullByLocalId(created.localId)
        assertEquals(SyncStatus.PENDING_CREATE.wire, stored?.tenant?.syncStatus)
        assertEquals(listOf("Contacto Nuevo"), stored?.contacts?.map { it.name })
    }

    @Test
    fun `observa inquilinos filtrando por texto y estado`() = runBlocking {
        repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Ana Activa",
                city = "Asunción",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        seedTenant(localId = "terminado", serverId = 44, name = "Bruno Terminado")
        database.tenantDao().upsert(
            database.tenantDao().byLocalId("terminado")!!.copy(status = TenantStatus.TERMINATED.wire),
        )

        assertEquals(1, repository.observeTenants("ana", null).first().size)
        assertEquals(1, repository.observeTenants("", TenantStatus.TERMINATED).first().size)
        val active = repository.observeTenants("", TenantStatus.ACTIVE).first().single()
        assertEquals(active.localId, repository.observeTenant(active.localId).first()?.localId)
        assertEquals(listOf(5), active.properties.map { it.propertyId })
    }

    @Test
    fun `addDeposit requiere server_id y registra el movimiento contra el server`() = runBlocking {
        val pending = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Sin server",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val missing = repository.addDeposit(
            pending.localId,
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "100000.00",
                date = "2026-01-05",
                paymentType = PaymentType.CASH,
            ),
        )
        assertTrue(missing.exceptionOrNull() is ApiFailure.Validation)

        seedTenant(
            localId = "local-21",
            serverId = 21,
            deposits = listOf(
                SecurityDepositEntity(
                    tenantLocalId = "local-21",
                    serverId = 3,
                    kind = "entry",
                    amount = "1500000.00",
                    date = "2026-01-05",
                    paymentType = "transfer",
                ),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = """{"id":31,"kind":"refund","amount":"500000.00","date":"2026-06-01","payment_type":"cash","reference":"REC-1","created_at":"2026-06-01T10:00:00Z","updated_at":"2026-06-01T10:00:00Z"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    depositBalance = "1000000.00",
                    depositsJson = """[{"id":3,"kind":"entry","amount":"1500000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"},{"id":31,"kind":"refund","amount":"500000.00","date":"2026-06-01","payment_type":"cash","reference":"REC-1","created_at":"2026-06-01T10:00:00Z","updated_at":"2026-06-01T10:00:00Z"}]""",
                ),
            ),
        )

        val deposit = repository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.REFUND,
                amount = "500000.00",
                date = "2026-06-01",
                paymentType = PaymentType.CASH,
                reference = "REC-1",
            ),
        ).getOrThrow()

        assertEquals(31, deposit.id)
        assertEquals(SecurityDepositKind.REFUND, deposit.kind)
        assertEquals(PaymentType.CASH, deposit.paymentType)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/tenants/21/deposits", request.target)
        val headerKey = request.headers["Idempotency-Key"]
        assertNotNull(headerKey)
        assertNotNull(UUID.fromString(headerKey))
        assertTrue(request.bodyText().contains("\"kind\":\"refund\""))
        assertTrue(request.bodyText().contains("\"payment_type\":\"cash\""))
        val refresh = server.takeRequest()
        assertEquals("GET", refresh.method)
        assertEquals("/api/v1/tenants/21", refresh.target)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals(2, stored?.deposits?.size)
        assertEquals("1000000.00", stored?.tenant?.depositBalance)
    }

    @Test
    fun `addDeposit con metodo custom tolera payment_type nulo en la respuesta`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = """{"id":31,"kind":"entry","amount":"1500000.00","date":"2026-01-05","payment_type":null,"payment_method":"alias_sipap","payment_method_label":"Alias SIPAP","reference":"DEP-1","created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    depositBalance = "1500000.00",
                    depositsJson = """[{"id":31,"kind":"entry","amount":"1500000.00","date":"2026-01-05","payment_type":null,"payment_method":"alias_sipap","payment_method_label":"Alias SIPAP","reference":"DEP-1","created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}]""",
                ),
            ),
        )

        val deposit = repository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "1500000.00",
                date = "2026-01-05",
                paymentType = PaymentType.OTHER,
                paymentMethod = "alias_sipap",
                reference = "DEP-1",
            ),
        ).getOrThrow()

        assertEquals(31, deposit.id)
        assertEquals(PaymentType.OTHER, deposit.paymentType)
        assertEquals("alias_sipap", deposit.paymentMethodCode)
        assertEquals("Alias SIPAP", deposit.paymentMethodLabel)
        val request = server.takeRequest()
        assertTrue(request.bodyText().contains("\"payment_method\":\"alias_sipap\""))
        val stored = database.tenantDao().depositsFor("local-21").single()
        assertEquals("other", stored.paymentType)
        assertEquals("alias_sipap", stored.paymentMethod)
    }

    @Test
    fun `addDeposit traduce 409 a Conflict con code y mensaje`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("DEPOSIT_REFUND_EXCEEDS_BALANCE", "El reintegro supera el saldo"),
            ),
        )

        val result = repository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.REFUND,
                amount = "999999.00",
                date = "2026-06-01",
                paymentType = PaymentType.OTHER,
            ),
        )

        val failure = result.exceptionOrNull() as ApiFailure.Conflict
        assertEquals("DEPOSIT_REFUND_EXCEEDS_BALANCE", failure.code)
        assertTrue(failure.message.orEmpty().contains("reintegro"))
    }

    @Test
    fun `renew envia POST renew y hace upsert de la respuesta en Room`() = runBlocking {
        seedTenant(
            localId = "local-21",
            serverId = 21,
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-21", name = "Viejo")),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(
                    id = 21,
                    name = "Renovado",
                    renewalCount = 2,
                    status = "active",
                    contactsJson = """[{"id":8,"name":"Contacto Nuevo","email":null,"phone1":null,"phone2":null}]""",
                ),
            ),
        )

        val renewed = repository.renew("local-21").getOrThrow()

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/tenants/21/renew", request.target)
        assertNotNull(UUID.fromString(request.headers["Idempotency-Key"]))
        assertEquals(2, renewed.renewalCount)
        val refreshed = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Renovado", refreshed?.tenant?.name)
        assertEquals(2, refreshed?.tenant?.renewalCount)
        assertEquals(listOf("Contacto Nuevo"), refreshed?.contacts?.map { it.name })
        assertEquals(SyncStatus.SYNCED.wire, refreshed?.tenant?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.TENANT_RENEWAL_EPOCH))
    }

    @Test
    fun `renew sin server_id devuelve Validation y 409 devuelve Conflict`() = runBlocking {
        val pending = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Sin sync",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        assertTrue(repository.renew(pending.localId).exceptionOrNull() is ApiFailure.Validation)

        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("TENANT_TERMINATED", "El inquilino está terminado"),
            ),
        )

        val failure = repository.renew("local-21").exceptionOrNull() as ApiFailure.Conflict
        assertEquals("TENANT_TERMINATED", failure.code)
        assertTrue(failure.message.orEmpty().contains("terminado"))
        assertFalse(database.tenantDao().all().isEmpty())
    }

    @Test
    fun `addDeposit envia Idempotency-Key y reusa la misma key al reintentar`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        val key = UUID.randomUUID().toString()
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "100000.00",
            date = "2026-01-05",
            paymentType = PaymentType.TRANSFER,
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
                code = 201,
                headers = jsonHeaders(),
                body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    depositBalance = "100000.00",
                    depositsJson = """[{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}]""",
                ),
            ),
        )

        val first = repository.addDeposit("local-21", draft, key)
        assertTrue(first.isFailure)
        val firstRequest = server.takeRequest()
        assertEquals("POST", firstRequest.method)
        assertEquals("/api/v1/tenants/21/deposits", firstRequest.target)
        assertEquals(key, firstRequest.headers["Idempotency-Key"])

        val retry = repository.addDeposit("local-21", draft, key).getOrThrow()
        val retryRequest = server.takeRequest()
        assertEquals("POST", retryRequest.method)
        assertEquals(key, retryRequest.headers["Idempotency-Key"])
        assertEquals(31, retry.id)
        assertEquals(1, database.tenantDao().fullByLocalId("local-21")?.deposits?.size)
    }

    @Test
    fun `addDeposit descarta la escritura si cambio la generacion de sesion durante el request`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target == "/api/v1/tenants/21/deposits") {
                    entered.countDown()
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw AssertionError("No se liberó el depósito")
                    }
                    return MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
                    )
                }
                return MockResponse(code = 404)
            }
        }

        val job = async(Dispatchers.IO) {
            repository.addDeposit(
                "local-21",
                SecurityDepositDraft(
                    kind = SecurityDepositKind.ENTRY,
                    amount = "100000.00",
                    date = "2026-01-05",
                    paymentType = PaymentType.TRANSFER,
                ),
                "key-deposito",
            )
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        tokens.advanceSession()
        release.countDown()
        val result = job.await()
        assertTrue(result.exceptionOrNull() is ApiFailure.Unauthorized)

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertTrue(stored?.deposits.orEmpty().isEmpty())
        assertEquals("0.00", stored?.tenant?.depositBalance)
        assertEquals(0L, database.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
    }

    @Test
    fun `addDeposit escribe deposito y epoch en la misma transaccion Room`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 500,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )
        val before = database.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH)

        repository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "100000.00",
                date = "2026-01-05",
                paymentType = PaymentType.TRANSFER,
            ),
            "key-deposito",
        ).getOrThrow()

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals(listOf(31), stored?.deposits?.map { it.serverId })
        assertEquals("100000.00", stored?.tenant?.depositBalance)
        assertEquals(before + 1, database.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
    }

    @Test
    fun `renew descarta la escritura y falla si cambio la sesion durante el request`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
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
                            body = tenantJson(id = 21, name = "Renovado", renewalCount = 1),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val job = async(Dispatchers.IO) { repository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        tokens.advanceSession()
        releaseRenew.countDown()

        val result = job.await()
        assertTrue(result.exceptionOrNull() is ApiFailure.Unauthorized)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Original", stored?.tenant?.name)
        assertEquals(0, stored?.tenant?.renewalCount)
        assertEquals(SyncStatus.SYNCED.wire, stored?.tenant?.syncStatus)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `addDeposit refresca solo el saldo y los depositos sin pisar una edicion durante el GET`() = runBlocking {
        seedTenant(
            localId = "local-21",
            serverId = 21,
            name = "Nombre A",
            contacts = listOf(TenantContactEntity(tenantLocalId = "local-21", name = "Contacto Local")),
            properties = listOf(
                TenantPropertyEntity(tenantLocalId = "local-21", propertyId = 5, rent = "100.00"),
            ),
        )
        val getEntered = CountDownLatch(1)
        val releaseGet = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target.orEmpty()
                return when {
                    target == "/api/v1/tenants/21/deposits" && request.method == "POST" -> MockResponse(
                        code = 201,
                        headers = jsonHeaders(),
                        body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
                    )
                    target == "/api/v1/tenants/21" && request.method == "GET" -> {
                        getEntered.countDown()
                        if (!releaseGet.await(5, TimeUnit.SECONDS)) {
                            throw AssertionError("No se liberó el GET de inquilinos")
                        }
                        MockResponse(
                            code = 200,
                            headers = jsonHeaders(),
                            body = tenantJson(
                                id = 21,
                                name = "Servidor",
                                depositBalance = "2000000.00",
                                depositsJson = """[{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"},{"id":32,"kind":"entry","amount":"1900000.00","date":"2026-02-05","payment_type":"cash","reference":null,"created_at":"2026-02-05T10:00:00Z","updated_at":"2026-02-05T10:00:00Z"}]""",
                            ),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val job = async(Dispatchers.IO) {
            repository.addDeposit(
                "local-21",
                SecurityDepositDraft(
                    kind = SecurityDepositKind.ENTRY,
                    amount = "100000.00",
                    date = "2026-01-05",
                    paymentType = PaymentType.TRANSFER,
                ),
            )
        }
        assertTrue(getEntered.await(5, TimeUnit.SECONDS))
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Nombre B",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Contacto Local")),
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        releaseGet.countDown()
        job.await().getOrThrow()

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Nombre B", stored?.tenant?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.tenant?.syncStatus)
        assertEquals("2000000.00", stored?.tenant?.depositBalance)
        assertEquals(listOf(31, 32), stored?.deposits?.map { it.serverId })
        assertEquals(listOf("Contacto Local"), stored?.contacts?.map { it.name })
        assertEquals(listOf(5), stored?.properties?.map { it.propertyId })
    }

    @Test
    fun `addDeposit con GET fallido no duplica el deposito si la respuesta se repite`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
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
                    else -> MockResponse(code = 404)
                }
            }
        }
        val key = UUID.randomUUID().toString()
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "100000.00",
            date = "2026-01-05",
            paymentType = PaymentType.TRANSFER,
        )

        repository.addDeposit("local-21", draft, key).getOrThrow()
        repository.addDeposit("local-21", draft, key).getOrThrow()

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals(1, stored?.deposits?.size)
        assertEquals("100000.00", stored?.tenant?.depositBalance)
    }

    @Test
    fun `renew con cambios pendientes falla sin tocar la cola ni llamar al server`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Pendiente",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val pending = database.pendingSyncOpDao().allFifo().single()

        val failure = repository.renew("local-21").exceptionOrNull()

        assertTrue(failure is ApiFailure.Validation)
        assertTrue(failure?.message.orEmpty().contains("cambios pendientes"))
        assertEquals(0, server.requestCount)
        val after = database.pendingSyncOpDao().allFifo().single()
        assertEquals(pending.id, after.id)
        assertEquals(pending.payloadJson, after.payloadJson)
    }

    @Test
    fun `renew con edicion durante el request conserva la edicion y actualiza contadores`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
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
                                name = "Renovado",
                                renewalCount = 2,
                                contactsJson = """[{"id":8,"name":"Contacto Nuevo","email":null,"phone1":null,"phone2":null}]""",
                            ),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val renewJob = async(Dispatchers.IO) { repository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Editado durante renovacion",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Contacto Editado")),
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val pendingDuring = database.pendingSyncOpDao().allFifo().single()
        releaseRenew.countDown()
        assertTrue(renewJob.await().isSuccess)

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado durante renovacion", stored?.tenant?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.tenant?.syncStatus)
        assertEquals(2, stored?.tenant?.renewalCount)
        assertEquals(listOf("Contacto Editado"), stored?.contacts?.map { it.name })
        val pendingAfter = database.pendingSyncOpDao().allFifo().single()
        assertEquals(pendingDuring.id, pendingAfter.id)
        assertTrue(pendingAfter.payloadJson.contains("Editado durante renovacion"))
    }

    @Test
    fun `renew con edicion pendiente actualiza endDate renovada en tenant y en el payload`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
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
                                name = "Renovado",
                                endDate = "2027-12-31",
                                renewalCount = 1,
                                contactsJson = "[]",
                            ),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val renewJob = async(Dispatchers.IO) { repository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Editado en vuelo",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        releaseRenew.countDown()
        assertTrue(renewJob.await().isSuccess)

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado en vuelo", stored?.tenant?.name)
        assertEquals("2027-12-31", stored?.tenant?.endDate)
        val pending = database.pendingSyncOpDao().allFifo().single()
        assertTrue(pending.payloadJson.contains("Editado en vuelo"))
        assertFalse(pending.payloadJson.contains("end_date"))
    }

    @Test
    fun `renew fresco aplica la endDate del servidor aunque el usuario edite durante el request`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val renewEntered = CountDownLatch(1)
        val releaseRenew = CountDownLatch(1)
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
                                name = "Renovado",
                                endDate = "2027-12-31",
                                renewalCount = 1,
                                contactsJson = "[]",
                            ),
                        )
                    }
                    else -> MockResponse(code = 404)
                }
            }
        }

        val renewJob = async(Dispatchers.IO) { repository.renew("local-21") }
        assertTrue(renewEntered.await(5, TimeUnit.SECONDS))
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Editado en vuelo",
                beginDate = "2026-01-01",
                endDate = "2028-06-30",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        releaseRenew.countDown()
        assertTrue(renewJob.await().isSuccess)

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("2027-12-31", stored?.tenant?.endDate)
        val pending = database.pendingSyncOpDao().allFifo().single()
        assertTrue(pending.payloadJson.contains("\"end_date\":\"2028-06-30\""))
    }

    @Test
    fun `addDeposit refresca saldo desde el server sin pisar ediciones pendientes`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Editado local",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                contacts = listOf(TenantContactDraft(name = "Contacto Local")),
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val pendingBefore = database.pendingSyncOpDao().allFifo().single()

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = """{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(
                    id = 21,
                    name = "Servidor",
                    depositBalance = "2000000.00",
                    depositsJson = """[{"id":31,"kind":"entry","amount":"100000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"},{"id":32,"kind":"entry","amount":"1900000.00","date":"2026-02-05","payment_type":"cash","reference":null,"created_at":"2026-02-05T10:00:00Z","updated_at":"2026-02-05T10:00:00Z"}]""",
                ),
            ),
        )

        repository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "100000.00",
                date = "2026-01-05",
                paymentType = PaymentType.TRANSFER,
            ),
        ).getOrThrow()

        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Editado local", stored?.tenant?.name)
        assertEquals(SyncStatus.PENDING_UPDATE.wire, stored?.tenant?.syncStatus)
        assertEquals("2000000.00", stored?.tenant?.depositBalance)
        assertEquals(listOf(31, 32), stored?.deposits?.map { it.serverId })
        assertEquals(listOf("Contacto Local"), stored?.contacts?.map { it.name })
        assertEquals(pendingBefore.id, database.pendingSyncOpDao().allFifo().single().id)
    }

    @Test
    fun `borrar inquilino con CREATE despachado conserva el CREATE y encola DELETE con server_id nulo`() = runBlocking {
        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "En vuelo",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "100.00")),
            ),
        ).getOrThrow()
        val createOp = database.pendingSyncOpDao().allFifo().single()
        database.pendingSyncOpDao().markDispatched(createOp.id, 44L)

        repository.delete(created.localId).getOrThrow()

        assertNull(database.tenantDao().byLocalId(created.localId))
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
                        throw AssertionError("No se liberó el pull de inquilinos")
                    }
                    return MockResponse(
                        code = 200,
                        headers = jsonHeaders(),
                        body = syncPullJson(serverTime = "2026-12-09T12:00:00Z"),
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

        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))
        syncState.setLastSyncAt(SyncEntityType.TENANT, "2026-12-10T00:00:00Z", syncState.generation())
        assertEquals("2026-12-10T00:00:00Z", syncState.lastSyncAt(SyncEntityType.TENANT))
    }

    @Test
    fun `applyPull con sesion cambiada no escribe ni avanza el cursor`() = runBlocking {
        val sessionId = tokens.sessionId
        tokens.advanceSession()
        val response = SyncPullResponseDto(
            serverTime = "2026-12-11T10:00:00Z",
            tenants = listOf(
                TenantDto(
                    id = 61,
                    leaseId = 3,
                    name = "Remoto",
                    beginDate = "2026-01-01",
                    endDate = "2026-12-31",
                ),
            ),
        )

        val result = repository.applyPull(response, sessionId)

        assertTrue(result.isFailure)
        assertNull(database.tenantDao().byServerId(61))
        assertNull(syncState.lastSyncAt(SyncEntityType.TENANT))
    }

    @Test
    fun `renew reusa la key persistida entre reintentos y repos y la limpia al exito`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )

        assertTrue(repository.renew("local-21").isFailure)
        val firstKey = server.takeRequest().headers["Idempotency-Key"]
        assertNotNull(firstKey)
        assertEquals(firstKey, syncState.renewalKey("local-21"))

        val otherScreenRepository = DefaultTenantRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.tenantDao(),
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(id = 21, name = "Renovado", renewalCount = 1),
            ),
        )

        assertTrue(otherScreenRepository.renew("local-21").isSuccess)
        assertEquals(firstKey, server.takeRequest().headers["Idempotency-Key"])
        assertNull(syncState.renewalKey("local-21"))

        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(id = 21, name = "Renovado", renewalCount = 2),
            ),
        )
        assertTrue(repository.renew("local-21").isSuccess)
        val nextKey = server.takeRequest().headers["Idempotency-Key"]
        assertNotNull(nextKey)
        assertTrue(nextKey != firstKey)
    }

    @Test
    fun `patch de inquilino no reenvia hijos sin cambios cuando cambia el orden de la relacion`() {
        val existing = TenantWithChildren(
            tenant = TenantEntity(
                localId = "local-1",
                serverId = 5,
                reference = "REF",
                leaseId = 3,
                name = "Original",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
            contacts = listOf(
                TenantContactEntity(id = 2, tenantLocalId = "local-1", serverId = 12, name = "B"),
                TenantContactEntity(id = 1, tenantLocalId = "local-1", serverId = 11, name = "A"),
            ),
            properties = listOf(
                TenantPropertyEntity(id = 2, tenantLocalId = "local-1", propertyId = 7, rent = "2000.00"),
                TenantPropertyEntity(id = 1, tenantLocalId = "local-1", propertyId = 5, rent = "1500.00"),
            ),
            deposits = emptyList(),
        )
        val draft = TenantDraft(
            reference = "REF",
            leaseId = 3,
            name = "Renombrado",
            beginDate = "2026-01-01",
            endDate = "2026-12-31",
            contacts = listOf(
                TenantContactDraft(name = "A"),
                TenantContactDraft(name = "B"),
            ),
            properties = listOf(
                TenantPropertyDraft(propertyId = 5, rent = "1500.00"),
                TenantPropertyDraft(propertyId = 7, rent = "2000.00"),
            ),
        )

        val patch = draft.toPatchJson(testJson, existing)

        assertTrue(patch.containsKey("name"))
        assertFalse(patch.containsKey("contacts"))
        assertFalse(patch.containsKey("properties"))
    }

    @Test
    fun `renew con key legacy sin baseline no pisa nombre ni end_date locales`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Nombre Nuevo")
        val current = database.tenantDao().byLocalId("local-21")!!
        database.tenantDao().upsert(
            current.copy(
                name = "Nombre Nuevo",
                endDate = "2028-06-30",
                updatedAt = "2026-12-05T10:00:00Z",
            ),
        )
        syncState.setRenewalKey("local-21", UUID.randomUUID().toString())
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(
                    id = 21,
                    name = "Snapshot Viejo",
                    endDate = "2027-12-31",
                    renewalCount = 2,
                    contactsJson = "[]",
                    propertiesJson = "[]",
                ),
            ),
        )

        val renewed = repository.renew("local-21").getOrThrow()

        assertEquals("Nombre Nuevo", renewed.name)
        assertEquals("2028-06-30", renewed.endDate)
        assertEquals(2, renewed.renewalCount)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("Nombre Nuevo", stored?.tenant?.name)
        assertEquals("2028-06-30", stored?.tenant?.endDate)
        assertEquals(2, stored?.tenant?.renewalCount)
        assertNull(syncState.renewalKey("local-21"))
    }

    @Test
    fun `interrupcion al guardar el registro de renovacion no deja key sin baseline`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        val interrupted = object : SyncStateStorage by syncState {
            override suspend fun saveRenewalRecord(tenantLocalId: String, record: RenewalRecord) {
                throw IOException("escritura interrumpida")
            }
        }
        val interruptedRepository = repositoryWith(interrupted)

        val failed = interruptedRepository.renew("local-21")

        assertTrue(failed.isFailure)
        assertNull(syncState.renewalRecord("local-21"))
        assertNull(syncState.renewalKey("local-21"))
        assertEquals(0, server.requestCount)

        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(id = 21, name = "Renovado", endDate = "2027-12-31", renewalCount = 1),
            ),
        )
        val renewed = repository.renew("local-21").getOrThrow()
        assertNull(syncState.renewalKey("local-21"))
        assertEquals("2027-12-31", renewed.endDate)
    }

    @Test
    fun `renew fresco tras fallo previo sin commit aplica la endDate del servidor`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        server.enqueue(
            MockResponse(
                code = 503,
                headers = jsonHeaders(),
                body = errorJson("UNAVAILABLE", "Servicio no disponible"),
            ),
        )

        assertTrue(repository.renew("local-21").isFailure)
        val firstKey = server.takeRequest().headers["Idempotency-Key"]
        assertNotNull(firstKey)
        val current = database.tenantDao().byLocalId("local-21")!!
        database.tenantDao().upsert(
            current.copy(endDate = "2027-01-31", updatedAt = "2026-12-05T10:00:00Z"),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(false),
                body = tenantJson(
                    id = 21,
                    name = "Renovado",
                    endDate = "2028-01-31",
                    renewalCount = 1,
                    contactsJson = "[]",
                    propertiesJson = "[]",
                ),
            ),
        )

        val renewed = repository.renew("local-21").getOrThrow()

        assertEquals(firstKey, server.takeRequest().headers["Idempotency-Key"])
        assertEquals("2028-01-31", renewed.endDate)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("2028-01-31", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
    }

    @Test
    fun `retry replay con edicion local de end_date preserva la edicion`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val key = UUID.randomUUID().toString()
        syncState.saveRenewalRecord(
            "local-21",
            RenewalRecord(
                key = key,
                baseline = RenewalBaseline(
                    endDate = "2026-12-31",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
            ),
        )
        val current = database.tenantDao().byLocalId("local-21")!!
        database.tenantDao().upsert(
            current.copy(endDate = "2027-01-31", updatedAt = "2026-12-05T10:00:00Z"),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(true),
                body = tenantJson(
                    id = 21,
                    name = "Renovado",
                    endDate = "2027-12-31",
                    renewalCount = 1,
                    contactsJson = "[]",
                    propertiesJson = "[]",
                ),
            ),
        )

        val renewed = repository.renew("local-21").getOrThrow()

        assertEquals(key, server.takeRequest().headers["Idempotency-Key"])
        assertEquals("2027-01-31", renewed.endDate)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertEquals("2027-01-31", stored?.tenant?.endDate)
        assertEquals(1, stored?.tenant?.renewalCount)
    }

    @Test
    fun `replay con end_date igual a la baseline aplica la del servidor`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Original")
        val key = UUID.randomUUID().toString()
        syncState.saveRenewalRecord(
            "local-21",
            RenewalRecord(
                key = key,
                baseline = RenewalBaseline(
                    endDate = "2026-12-31",
                    updatedAt = "2026-12-01T10:00:00Z",
                ),
            ),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = renewHeaders(true),
                body = tenantJson(
                    id = 21,
                    name = "Renovado",
                    endDate = "2027-12-31",
                    renewalCount = 1,
                    contactsJson = "[]",
                    propertiesJson = "[]",
                ),
            ),
        )

        val renewed = repository.renew("local-21").getOrThrow()

        assertEquals(key, server.takeRequest().headers["Idempotency-Key"])
        assertEquals("2027-12-31", renewed.endDate)
    }

    @Test
    fun `addDeposit no llama a la API si la sesion cambia antes del envio`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        var advanced = false
        val changing = object : SyncStateStorage by syncState {
            override suspend fun generation(): Long {
                val value = syncState.generation()
                if (!advanced) {
                    advanced = true
                    tokens.advanceSession()
                }
                return value
            }
        }
        val changingRepository = repositoryWith(changing)

        val result = changingRepository.addDeposit(
            "local-21",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "100000.00",
                date = "2026-01-05",
                paymentType = PaymentType.TRANSFER,
            ),
            "key-deposito",
        )

        assertTrue(result.exceptionOrNull() is ApiFailure.Unauthorized)
        assertEquals(0, server.requestCount)
        assertTrue(database.tenantDao().depositsFor("local-21").isEmpty())
    }

    @Test
    fun `renew no llama a la API si la sesion cambia antes del envio`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        var advanced = false
        val changing = object : SyncStateStorage by syncState {
            override suspend fun generation(): Long {
                val value = syncState.generation()
                if (!advanced) {
                    advanced = true
                    tokens.advanceSession()
                }
                return value
            }
        }
        val changingRepository = repositoryWith(changing)

        val result = changingRepository.renew("local-21")

        assertTrue(result.exceptionOrNull() is ApiFailure.Unauthorized)
        assertEquals(0, server.requestCount)
        assertNull(syncState.renewalRecord("local-21"))
    }

    @Test
    fun `terminate offline bloquea explicitamente sin hacer HTTP ni encolar`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        networkMonitor.setOnline(false)

        val result = repository.terminate(
            tenantLocalId = "local-21",
            draft = TenantTerminationDraft(terminationDate = "2026-06-15"),
        )

        assertTrue(result.isFailure)
        val failure = result.exceptionOrNull() as ApiFailure.Validation
        assertEquals(DefaultTenantRepository.OFFLINE_TERMINATE_CODE, failure.code)
        assertEquals(DefaultTenantRepository.OFFLINE_TERMINATE_MESSAGE, failure.detail)
        assertEquals(0, server.requestCount)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `terminate online envia Idempotency-Key actualiza Room inquilino propiedad liberada y borra alquileres futuros`() = runBlocking {
        seedTenant(
            localId = "local-21",
            serverId = 21,
            properties = listOf(
                TenantPropertyEntity(
                    tenantLocalId = "local-21",
                    serverId = 2,
                    propertyId = 5,
                    rent = "1500000.00",
                    entryDate = "2026-01-01",
                ),
            ),
        )
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-5",
                serverId = 5,
                name = "Depto Centro",
                type = "apartment",
                status = "occupied",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-01-01T00:00:00Z",
                updatedAt = "2026-01-01T00:00:00Z",
            ),
        )
        database.rentDao().upsertRents(
            listOf(
                RentEntity(
                    id = 201,
                    tenantId = 21,
                    tenantName = "Inquilino",
                    term = 2026060100L,
                    year = 2026,
                    month = 6,
                    periodStart = "2026-06-01",
                    periodEnd = "2026-06-30",
                    dueDate = "2026-06-05",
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
                    detailLoaded = true,
                ),
                RentEntity(
                    id = 202,
                    tenantId = 21,
                    tenantName = "Inquilino",
                    term = 2026070100L,
                    year = 2026,
                    month = 7,
                    periodStart = "2026-07-01",
                    periodEnd = "2026-07-31",
                    dueDate = "2026-07-05",
                    preTaxAmount = "1500000.00",
                    charges = "0.00",
                    debts = "0.00",
                    discount = "0.00",
                    vat = "0.00",
                    balance = "0.00",
                    grandTotal = "1500000.00",
                    payment = "0.00",
                    remaining = "1500000.00",
                    status = "not_due",
                    detailLoaded = false,
                ),
            ),
        )

        val key = UUID.randomUUID().toString()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantTerminationJson(
                    terminationDate = "2026-06-15",
                    finalRentBalance = "750000.00",
                    depositReceived = "1500000.00",
                    depositRefunded = "1000000.00",
                    depositNet = "500000.00",
                    netSettlement = "250000.00",
                ),
            ),
        )

        val result = repository.terminate(
            tenantLocalId = "local-21",
            draft = TenantTerminationDraft(
                terminationDate = "2026-06-15",
                refundDepositAmount = "1000000.00",
                refundPaymentType = PaymentType.TRANSFER,
                refundReference = "DEV-01",
                notes = "Cierre acordado",
            ),
            idempotencyKey = key,
        ).getOrThrow()

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/tenants/21/terminate", req.target)
        assertEquals(key, req.headers["Idempotency-Key"])
        assertTrue(req.bodyText().contains("\"termination_date\":\"2026-06-15\""))
        assertTrue(req.bodyText().contains("\"refund_deposit_amount\":\"1000000.00\""))
        assertTrue(req.bodyText().contains("\"refund_payment_type\":\"transfer\""))

        assertEquals(TenantStatus.TERMINATED, result.tenant.status)
        assertEquals("2026-06-15", result.tenant.terminationDate)
        assertEquals(BigDecimal("750000.00"), result.settlement.finalRentBalance)
        assertEquals(BigDecimal("500000.00"), result.settlement.depositNet)
        assertEquals(BigDecimal("250000.00"), result.settlement.netSettlement)
        assertEquals(1, result.releasedProperties.size)
        assertEquals("vacant", result.releasedProperties.single().status)

        val storedTenant = database.tenantDao().fullByLocalId("local-21")
        assertEquals(TenantStatus.TERMINATED.wire, storedTenant?.tenant?.status)
        assertEquals("2026-06-15", storedTenant?.tenant?.terminationDate)
        assertEquals("2026-06-15", storedTenant?.properties?.single()?.exitDate)
        assertEquals("500000.00", storedTenant?.tenant?.depositBalance)

        val storedProperty = database.propertyDao().byServerId(5)
        assertEquals("vacant", storedProperty?.status)

        val juneRent = database.rentDao().byId(201)
        assertNotNull(juneRent)
        assertEquals("2026-06-15", juneRent?.periodEnd)
        assertFalse(juneRent?.detailLoaded == true)
        assertNull(database.rentDao().byId(202))

        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.TENANT_ONLINE_EPOCH))
        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH))
        assertEquals(1L, syncState.onlineEpoch(SyncEntityType.PROPERTY))
        assertEquals(1, trigger.calls)
    }

    @Test
    fun `terminate traduce 409 a Conflict`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21)
        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("TENANT_TERMINATED", "El contrato ya fue terminado."),
            ),
        )

        val result = repository.terminate(
            tenantLocalId = "local-21",
            draft = TenantTerminationDraft(terminationDate = "2026-06-15"),
        )

        val failure = result.exceptionOrNull() as ApiFailure.Conflict
        assertEquals("TENANT_TERMINATED", failure.code)
        assertTrue(failure.message.orEmpty().contains("terminado"))
    }

    @Test
    fun `crear editar y borrar inquilino actualiza status occupied y vacant en PropertyEntity`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-5",
                serverId = 5,
                name = "Depto 5",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-01-01T00:00:00Z",
                updatedAt = "2026-01-01T00:00:00Z",
            ),
        )
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-6",
                serverId = 6,
                name = "Depto 6",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-01-01T00:00:00Z",
                updatedAt = "2026-01-01T00:00:00Z",
            ),
        )

        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Inquilino Activo",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1500000.00")),
            ),
        ).getOrThrow()

        assertEquals("occupied", database.propertyDao().byServerId(5)?.status)
        assertEquals("vacant", database.propertyDao().byServerId(6)?.status)

        repository.update(
            created.localId,
            TenantDraft(
                leaseId = 3,
                name = "Inquilino Activo",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 6, rent = "1600000.00")),
            ),
        ).getOrThrow()

        assertEquals("vacant", database.propertyDao().byServerId(5)?.status)
        assertEquals("occupied", database.propertyDao().byServerId(6)?.status)

        repository.delete(created.localId).getOrThrow()

        assertEquals("vacant", database.propertyDao().byServerId(6)?.status)
    }

    @Test
    fun `pull sync de inquilino actualiza status occupied al asignar y vacant al terminar o borrar`() = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = "prop-9",
                serverId = 9,
                name = "Depto 9",
                type = "apartment",
                status = "vacant",
                syncStatus = SyncStatus.SYNCED.wire,
                createdAt = "2026-01-01T00:00:00Z",
                updatedAt = "2026-01-01T00:00:00Z",
            ),
        )

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-03T09:00:00Z",
                    tenantsJson = tenantJson(
                        id = 22,
                        name = "Inquilino Pull",
                        propertiesJson = """[{"id":5,"property_id":9,"rent":"2000.00","expenses":[],"entry_date":null,"exit_date":null}]""",
                    ),
                ),
            ),
        )
        repository.pullDelta().getOrThrow()
        assertEquals("occupied", database.propertyDao().byServerId(9)?.status)

        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = syncPullJson(
                    serverTime = "2026-12-04T09:00:00Z",
                    tenantsJson = tenantJson(
                        id = 22,
                        name = "Inquilino Pull",
                        status = "terminated",
                        terminationDate = "2026-12-04",
                        propertiesJson = """[{"id":5,"property_id":9,"rent":"2000.00","expenses":[],"entry_date":null,"exit_date":"2026-12-04"}]""",
                    ),
                ),
            ),
        )
        repository.pullDelta().getOrThrow()
        assertEquals("vacant", database.propertyDao().byServerId(9)?.status)
    }

    @Test
    fun `descartar conflicto de inquilino restaura el grafo remoto y limpia la cola`() = runBlocking {
        seedTenant(localId = "local-21", serverId = 21, name = "Local")
        repository.update(
            "local-21",
            TenantDraft(
                leaseId = 3,
                name = "Cambio local",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "9999.00")),
            ),
        ).getOrThrow()
        database.tenantDao().upsert(
            database.tenantDao().byLocalId("local-21")!!.copy(syncStatus = SyncStatus.FAILED_CONFLICT.wire),
        )
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = tenantJson(id = 21, name = "Version servidor"),
            ),
        )

        repository.discardLocalChange("local-21").getOrThrow()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/tenants/21", request.target)
        val stored = database.tenantDao().fullByLocalId("local-21")
        assertNotNull(stored)
        assertEquals("Version servidor", stored?.tenant?.name)
        assertEquals(SyncStatus.SYNCED.wire, stored?.tenant?.syncStatus)
        assertEquals(1, stored?.contacts?.size)
        assertEquals(5, stored?.properties?.single()?.propertyId)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `descartar un alta local de inquilino elimina la fila sin llamar al servidor`() = runBlocking {
        val created = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Solo local",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1000.00")),
            ),
        ).getOrThrow()

        repository.discardLocalChange(created.localId).getOrThrow()

        assertNull(database.tenantDao().byLocalId(created.localId))
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `deleteCheck del inquilino mapea conteos y bloqueo`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = deleteCheckJson(
                    resource = "tenant",
                    id = 21,
                    name = "Ana Pérez",
                    blocked = true,
                    reason = "El inquilino tiene depósitos o pagos registrados.",
                    countsJson = "{\"rents\":3,\"rent_payments\":2,\"deposit_entries\":1," +
                        "\"documents\":4,\"contacts\":1,\"property_assignments\":1}",
                ),
            ),
        )

        val check = repository.deleteCheck(21).getOrThrow()

        assertEquals("tenant", check.resource)
        assertEquals(21, check.id)
        assertTrue(check.blocked)
        assertEquals("El inquilino tiene depósitos o pagos registrados.", check.reason)
        assertEquals(3, check.counts["rents"])
        assertEquals(2, check.counts["rent_payments"])
        assertEquals(1, check.counts["deposit_entries"])
        assertEquals(4, check.counts["documents"])
        assertEquals(1, check.counts["contacts"])
        assertEquals(1, check.counts["property_assignments"])
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/tenants/21/delete-check", request.target)
    }

    @Test
    fun `duplicateWarning del inquilino compara nombre y documento`() = runBlocking {
        val first = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Ana Pérez",
                taxId = "800123",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1000.00")),
            ),
        ).getOrThrow()
        assertNull(first.duplicateWarning)

        val byName = repository.create(
            TenantDraft(
                leaseId = 3,
                name = " ana pérez ",
                taxId = "999999",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1000.00")),
            ),
        ).getOrThrow()
        val nameWarning = byName.duplicateWarning
        assertNotNull(nameWarning)
        assertEquals(listOf("name"), nameWarning?.fields)
        assertEquals(first.name, nameWarning?.matches?.single()?.name)
        assertEquals("", nameWarning?.message)

        val byTaxId = repository.create(
            TenantDraft(
                leaseId = 3,
                name = "Otro Inquilino",
                taxId = "800123",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1000.00")),
            ),
        ).getOrThrow()
        val taxWarning = byTaxId.duplicateWarning
        assertNotNull(taxWarning)
        assertEquals(listOf("tax_id"), taxWarning?.fields)
        assertEquals("800123", taxWarning?.matches?.single()?.taxId)
        assertEquals("", taxWarning?.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `fallo al leer duplicados no rompe el alta ni duplica la operacion pendiente`() = runBlocking {
        val failingDao = object : TenantDao by database.tenantDao() {
            override suspend fun all(): List<TenantEntity> = throw IllegalStateException("lectura fallida")
        }
        val failingRepository = DefaultTenantRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = failingDao,
            opDao = database.pendingSyncOpDao(),
            syncState = syncState,
            syncTrigger = trigger,
            json = testJson,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )

        val created = failingRepository.create(
            TenantDraft(
                leaseId = 3,
                name = "Ana Pérez",
                taxId = "800123",
                beginDate = "2026-01-01",
                endDate = "2026-12-31",
                properties = listOf(TenantPropertyDraft(propertyId = 5, rent = "1000.00")),
            ),
        )

        assertTrue(created.isSuccess)
        assertNull(created.getOrThrow().duplicateWarning)
        assertEquals(1, database.tenantDao().all().size)
        assertEquals(1, database.pendingSyncOpDao().allFifo().size)
        assertEquals(0, server.requestCount)
    }
}
