package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LeaseEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.local.TenantEntity
import com.deptos.android.data.local.TenantPropertyEntity
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.testing.contractNearRenewalJson
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.leaseJson
import com.deptos.android.testing.propertyJson
import com.deptos.android.testing.searchJson
import com.deptos.android.testing.tenantJson
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
class SearchRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultSearchRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultSearchRepository(
            api = deptosApi(server.url("/")),
            propertyDao = database.propertyDao(),
            leaseDao = database.leaseDao(),
            tenantDao = database.tenantDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun seedProperty(
        localId: String,
        name: String,
        city: String? = "Asunción",
        serverId: Int? = null,
    ) = runBlocking {
        database.propertyDao().upsert(
            PropertyEntity(
                localId = localId,
                serverId = serverId,
                name = name,
                type = "apartment",
                city = city,
                status = "vacant",
                syncStatus = "SYNCED",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
    }

    private fun seedLease(
        localId: String,
        name: String,
        description: String? = null,
    ) = runBlocking {
        database.leaseDao().upsert(
            LeaseEntity(
                localId = localId,
                serverId = null,
                name = name,
                description = description,
                numberOfTerms = 12,
                timeRange = "months",
                active = true,
                autoRenew = false,
                syncStatus = "SYNCED",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
        )
    }

    private fun seedTenant(
        localId: String,
        name: String,
        serverId: Int? = null,
        reference: String? = null,
        company: String? = null,
        city: String? = null,
        taxId: String? = null,
        endDate: String = LocalDate.now(ZoneOffset.UTC).plusDays(30).toString(),
        status: TenantStatus = TenantStatus.ACTIVE,
        terminationDate: String? = null,
        propertyIds: List<Int> = emptyList(),
    ) = runBlocking {
        database.tenantDao().replaceWithChildren(
            entity = TenantEntity(
                localId = localId,
                serverId = serverId,
                reference = reference,
                leaseId = 3,
                name = name,
                company = company,
                taxId = taxId,
                city = city,
                beginDate = "2026-01-01",
                endDate = endDate,
                terminationDate = terminationDate,
                status = status.wire,
                syncStatus = "SYNCED",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
            ),
            contacts = emptyList(),
            properties = propertyIds.map { propertyId ->
                TenantPropertyEntity(
                    tenantLocalId = localId,
                    propertyId = propertyId,
                    rent = "1500000.00",
                )
            },
            deposits = emptyList(),
        )
    }

    @Test
    fun `busqueda local filtra Room por cada grupo sin distinguir mayusculas`() = runBlocking {
        seedProperty("p1", "Depto Centro")
        seedProperty("p2", "Oficina Norte", city = "Luque")
        seedLease("l1", "Residencial", description = "Vivienda en el centro")
        seedLease("l2", "Comercial")
        seedTenant("t1", "Ana Centro")
        seedTenant("t2", "Bruno", reference = "centro-100")
        seedTenant("t3", "Carla", company = "Centro SA")
        seedTenant("t4", "Dario", taxId = "CENTRO-9")
        seedTenant("t5", "Eva", city = "CENTRO")
        seedTenant("t6", "Facundo", city = "Luque")

        val results = repository.observeLocalResults("centro").first()

        assertEquals(listOf("Depto Centro"), results.properties.map { it.name })
        assertEquals(listOf("Residencial"), results.leases.map { it.name })
        assertEquals(setOf("t1", "t2", "t3", "t4", "t5"), results.tenants.map { it.localId }.toSet())
        assertTrue(repository.observeLocalResults("").first().isEmpty)
    }

    @Test
    fun `busqueda local limita a 20 resultados por grupo`() = runBlocking {
        repeat(25) { index ->
            seedProperty("p$index", "Depto $index Centro")
        }

        val results = repository.observeLocalResults("centro").first()

        assertEquals(20, results.properties.size)
    }

    @Test
    fun `searchRemote parsea la respuesta del servidor y envia q y limit`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = searchJson(
                    q = "centro",
                    propertiesJson = propertyJson(id = 5, name = "Depto Centro"),
                    leasesJson = leaseJson(id = 3, name = "Mensual", description = "Centro"),
                    tenantsJson = tenantJson(id = 21, name = "Inquilino Centro"),
                ),
            ),
        )

        val results = repository.searchRemote("centro").getOrThrow()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.target.orEmpty().startsWith("/api/v1/search?"))
        assertTrue(request.target.orEmpty().contains("q=centro"))
        assertTrue(request.target.orEmpty().contains("limit=10"))

        assertEquals(1, results.properties.size)
        assertEquals("Depto Centro", results.properties.single().name)
        assertEquals(5, results.properties.single().serverId)
        assertEquals(1, results.leases.size)
        assertEquals("Mensual", results.leases.single().name)
        val tenant = results.tenants.single()
        assertEquals(21, tenant.serverId)
        assertEquals("Inquilino Centro", tenant.name)
        assertEquals("REF-21", tenant.reference)
        assertEquals(1, tenant.contacts.size)
        assertEquals(1, tenant.properties.size)
        assertEquals(1, tenant.deposits.size)
    }

    @Test
    fun `searchRemote con texto vacio no llama al servidor`() = runBlocking {
        val results = repository.searchRemote("   ").getOrThrow()

        assertTrue(results.isEmpty)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `searchRemote traduce error del servidor a Result failure`() = runBlocking {
        server.enqueue(MockResponse(code = 500))

        val result = repository.searchRemote("center")

        assertTrue(result.isFailure)
    }

    @Test
    fun `vencimientos locales calculan el rango inclusive y los dias restantes`() = runBlocking {
        val today = LocalDate.now(ZoneOffset.UTC)
        seedProperty("prop-5", "Depto Centro", serverId = 5)
        seedTenant("a", "Hoy", endDate = today.toString())
        seedTenant(
            "b",
            "En tres",
            endDate = today.plusDays(3).toString(),
            propertyIds = listOf(5, 99),
        )
        seedTenant("c", "En siete", endDate = today.plusDays(7).toString())
        seedTenant("d", "En ocho", endDate = today.plusDays(8).toString())
        seedTenant("e", "Ayer", endDate = today.minusDays(1).toString())
        seedTenant(
            "f",
            "Terminado",
            endDate = today.plusDays(2).toString(),
            status = TenantStatus.TERMINATED,
        )
        seedTenant(
            "g",
            "Con fecha terminacion",
            endDate = today.plusDays(2).toString(),
            terminationDate = today.minusDays(5).toString(),
        )

        val contracts = repository.observeNearRenewal(7).first()

        assertEquals(listOf("a", "b", "c"), contracts.map { it.tenantLocalId })
        assertEquals(listOf(0, 3, 7), contracts.map { it.daysRemaining })
        assertEquals(
            listOf("Depto Centro", "#99"),
            contracts.first { it.tenantLocalId == "b" }.propertyNames,
        )
        assertEquals(today.plusDays(3).toString(), contracts.first { it.tenantLocalId == "b" }.endDate)
    }

    @Test
    fun `refreshNearRenewal consulta el endpoint y resuelve el localId cacheado`() = runBlocking {
        val endDate = LocalDate.now(ZoneOffset.UTC).plusDays(2).toString()
        seedTenant("local-21", "Cacheado", serverId = 21, endDate = endDate)
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[" +
                    contractNearRenewalJson(
                        tenantId = 21,
                        tenantName = "Cacheado",
                        endDate = endDate,
                        daysRemaining = 2,
                        propertyIds = listOf(5),
                        propertyNames = listOf("Depto Centro"),
                    ) + "," +
                    contractNearRenewalJson(
                        tenantId = 77,
                        tenantName = "Remoto",
                        endDate = endDate,
                        daysRemaining = 2,
                    ) + "]",
            ),
        )

        val fresh = repository.refreshNearRenewal(7).getOrThrow()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.target.orEmpty().startsWith("/api/v1/dashboard/contracts-near-renewal?"))
        assertTrue(request.target.orEmpty().contains("days=7"))

        assertEquals(2, fresh.size)
        assertEquals("local-21", fresh.first().tenantLocalId)
        assertEquals(21, fresh.first().tenantServerId)
        assertEquals("Depto Centro", fresh.first().propertyNames.single())
        assertNull(fresh.last().tenantLocalId)
        assertEquals(77, fresh.last().tenantServerId)
        assertTrue(fresh.last().propertyNames.isEmpty())
    }

    @Test
    fun `refreshNearRenewal devuelve failure si falla la red`() = runBlocking {
        server.enqueue(MockResponse(code = 500))

        val result = repository.refreshNearRenewal(7)

        assertTrue(result.isFailure)
    }
}
