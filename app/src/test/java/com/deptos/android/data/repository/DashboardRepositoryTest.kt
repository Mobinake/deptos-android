package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DashboardActivityEntity
import com.deptos.android.data.local.DashboardSummaryEntity
import com.deptos.android.data.local.DashboardTodosEntity
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpEntity
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.activityMonthJson
import com.deptos.android.testing.activityTenantJson
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.contractNearRenewalJson
import com.deptos.android.testing.dashboardActivityJson
import com.deptos.android.testing.dashboardSummaryJson
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.testJson
import com.deptos.android.testing.todoJson
import com.deptos.android.testing.todosJson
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
class DashboardRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var repository: DefaultDashboardRepository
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
        repository = buildRepository()
    }

    private fun buildRepository(): DefaultDashboardRepository = DefaultDashboardRepository(
        api = deptosApi(server.url("/")),
        db = database,
        dao = database.dashboardDao(),
        pendingSyncOpDao = database.pendingSyncOpDao(),
        json = testJson,
        syncState = syncState,
        sessionTokens = tokens,
    )

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    private fun summaryJson() = dashboardSummaryJson(
        nearRenewalJson = contractNearRenewalJson(
            tenantId = 21,
            tenantName = "Ana",
            endDate = "2026-12-31",
            daysRemaining = 2,
            propertyIds = listOf(5),
            propertyNames = listOf("Depto Centro"),
        ),
    )

    private fun todosBody() = todosJson(
        listOf(
            todoJson("setup_contract", "Crear una plantilla de contrato", completed = true),
            todoJson("setup_property", "Crear una propiedad", completed = false),
            todoJson("setup_tenant", "Crear un inquilino", completed = false, blocked = true),
            todoJson("setup_email", "Configurar el correo SMTP", completed = false, optional = true),
        ).joinToString(","),
    )

    private fun activityBody(year: Int = 2026, tenantName: String = "Ana"): String {
        val months = (1..12).joinToString(",") { month ->
            activityMonthJson(
                month = month,
                total = if (month == 1) "1500000.00" else "0.00",
                paid = if (month == 1) "1000000.00" else "0.00",
                balance = if (month == 1) "500000.00" else "0.00",
            )
        }
        return dashboardActivityJson(
            year = year,
            tenantsJson = activityTenantJson(
                tenantId = 1,
                tenantName = tenantName,
                reference = "C-1",
                monthsJson = months,
            ),
        )
    }

    @Test
    fun `refreshSummary persiste en Room y observeSummary emite el cache`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = summaryJson()))

        val result = repository.refreshSummary(7)

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/dashboard/summary?days=7", request.target)

        val cached = repository.observeSummary().first()
        assertNotNull(cached)
        assertEquals(2026, cached?.period?.year)
        assertEquals(3, cached?.properties?.total)
        assertEquals("66.67", cached?.properties?.occupancyRate)
        assertEquals("1500000.00", cached?.month?.expected)
        assertEquals("500000.00", cached?.month?.pending)
        assertEquals(listOf("Ana"), cached?.nearRenewal?.map { it.tenantName })
        assertEquals("500000.00", cached?.topDebtors?.single()?.totalDebt)
        assertNotNull(database.dashboardDao().summary())
        assertEquals(2026, database.dashboardDao().summary()?.year)
        assertEquals(12, database.dashboardDao().summary()?.month)
    }

    @Test
    fun `sin red refreshSummary falla y observeSummary sigue mostrando el cache`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = summaryJson()))
        assertTrue(repository.refreshSummary(7).isSuccess)
        server.takeRequest()
        val cached = repository.observeSummary().first()
        assertNotNull(cached)

        runCatching { server.close() }
        val offlineRepository = buildRepository()
        val result = offlineRepository.refreshSummary(7)

        assertTrue(result.exceptionOrNull() is ApiFailure.Network)
        assertEquals(cached, offlineRepository.observeSummary().first())
        assertNotNull(database.dashboardDao().summary())
    }

    @Test
    fun `refreshSummary con 403 devuelve Forbidden y no escribe cache`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 403,
                headers = jsonHeaders(),
                body = errorJson("FORBIDDEN", "Sin permiso para ver el panel"),
            ),
        )

        val result = repository.refreshSummary(7)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Forbidden)
        assertEquals("Sin permiso para ver el panel", (failure as ApiFailure.Forbidden).detail)
        assertNull(repository.observeSummary().first())
        assertNull(database.dashboardDao().summary())
    }

    @Test
    fun `respuesta que llega despues de cambiar de sesion no persiste en el cache`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                tokens.advanceSession()
                return MockResponse(code = 200, headers = jsonHeaders(), body = summaryJson())
            }
        }

        val result = repository.refreshSummary(7)

        assertTrue(result.isSuccess)
        assertNull(database.dashboardDao().summary())
        assertNull(repository.observeSummary().first())
    }

    @Test
    fun `refreshTodos guarda el checklist y sin red conserve los cuatro items`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = todosBody()))

        val result = repository.refreshTodos()

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/todos", request.target)
        assertEquals("", request.bodyText())

        val cached = repository.observeTodos().first()
        assertEquals(4, cached.size)
        assertEquals(
            listOf("setup_contract", "setup_property", "setup_tenant", "setup_email"),
            cached.map { it.key },
        )
        assertTrue(cached[0].completed)
        assertTrue(cached[2].blocked)
        assertTrue(cached[3].optional)
        assertNotNull(database.dashboardDao().todos())

        runCatching { server.close() }
        val offlineRepository = buildRepository()
        val offlineResult = offlineRepository.refreshTodos()

        assertTrue(offlineResult.exceptionOrNull() is ApiFailure.Network)
        assertEquals(cached, offlineRepository.observeTodos().first())
    }

    @Test
    fun `refreshActivity guarda por anio y observeActivity aisla cada anio`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = activityBody(year = 2026, tenantName = "Ana")))
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = activityBody(year = 2025, tenantName = "Bruno")))

        assertTrue(repository.refreshActivity(2026).isSuccess)
        assertEquals("/api/v1/dashboard/activity/2026", server.takeRequest().target)
        assertTrue(repository.refreshActivity(2025).isSuccess)
        assertEquals("/api/v1/dashboard/activity/2025", server.takeRequest().target)

        val activity2026 = repository.observeActivity(2026).first()
        assertEquals(2026, activity2026?.year)
        assertEquals("Ana", activity2026?.tenants?.single()?.tenantName)
        assertEquals(12, activity2026?.tenants?.single()?.months?.size)
        assertEquals("1500000.00", activity2026?.tenants?.single()?.months?.first()?.total)

        val activity2025 = repository.observeActivity(2025).first()
        assertEquals(2025, activity2025?.year)
        assertEquals("Bruno", activity2025?.tenants?.single()?.tenantName)

        assertNull(repository.observeActivity(2024).first())
        assertNull(database.dashboardDao().activity(2024))
    }

    @Test
    fun `sin red refreshActivity falla y observeActivity sigue mostrando el cache`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = activityBody(year = 2026)))
        assertTrue(repository.refreshActivity(2026).isSuccess)
        server.takeRequest()
        val cached = repository.observeActivity(2026).first()
        assertNotNull(cached)

        runCatching { server.close() }
        val offlineRepository = buildRepository()
        val result = offlineRepository.refreshActivity(2026)

        assertTrue(result.exceptionOrNull() is ApiFailure.Network)
        assertEquals(cached, offlineRepository.observeActivity(2026).first())
    }

    @Test
    fun `refreshActivity con error de validacion 422 devuelve Validation`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 422,
                headers = jsonHeaders(),
                body = errorJson("VALIDATION_ERROR", "Año fuera de rango"),
            ),
        )

        val result = repository.refreshActivity(1999)

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Validation)
        assertEquals("VALIDATION_ERROR", (failure as ApiFailure.Validation).code)
        assertNull(repository.observeActivity(1999).first())
    }

    @Test
    fun `payload corrupto en cache no rompe la observacion`() = runBlocking {
        database.dashboardDao().upsertSummary(
            DashboardSummaryEntity(year = 2026, month = 12, payloadJson = "{no-es-json", updatedAt = 1L),
        )
        database.dashboardDao().upsertTodos(
            DashboardTodosEntity(payloadJson = "{\"items\":\"roto\"}", updatedAt = 1L),
        )
        database.dashboardDao().upsertActivity(
            DashboardActivityEntity(year = 2026, payloadJson = "[]", updatedAt = 1L),
        )

        assertNull(repository.observeSummary().first())
        assertTrue(repository.observeTodos().first().isEmpty())
        assertNull(repository.observeActivity(2026).first())
    }

    @Test
    fun `observePendingOps refleja la cola de operaciones pendientes`() = runBlocking {
        assertEquals(0, repository.observePendingOps().first())

        database.pendingSyncOpDao().insert(
            PendingSyncOpEntity(
                localId = "p-1",
                entityType = "PROPERTY",
                operation = "CREATE",
                payloadJson = "{}",
                idempotencyKey = "key-1",
                createdAt = 1L,
            ),
        )
        assertEquals(1, repository.observePendingOps().first())

        val secondId = database.pendingSyncOpDao().insert(
            PendingSyncOpEntity(
                localId = "t-1",
                entityType = "TENANT",
                operation = "UPDATE",
                payloadJson = "{}",
                idempotencyKey = "key-2",
                createdAt = 2L,
            ),
        )
        assertEquals(2, repository.observePendingOps().first())

        database.pendingSyncOpDao().deleteById(secondId)
        assertEquals(1, repository.observePendingOps().first())

        database.pendingSyncOpDao().clear()
        assertEquals(0, repository.observePendingOps().first())
    }
}
