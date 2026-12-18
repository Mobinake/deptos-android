package com.deptos.android.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.LocalMetaKeys
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentAdjustmentDraft
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.MemorySyncStateStorage
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.monthlyRentsJson
import com.deptos.android.testing.rentDetailJson
import com.deptos.android.testing.rentPaymentJson
import com.deptos.android.testing.rentSummaryJson
import com.deptos.android.testing.testJson
import java.math.BigDecimal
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
class RentRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var database: DeptosDatabase
    private lateinit var networkMonitor: FakeNetworkMonitor
    private lateinit var repository: DefaultRentRepository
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
        networkMonitor = FakeNetworkMonitor(initialOnline = true)
        repository = DefaultRentRepository(
            api = deptosApi(server.url("/")),
            db = database,
            dao = database.rentDao(),
            syncState = syncState,
            networkMonitor = networkMonitor,
            sessionTokens = tokens,
        )
    }

    @After
    fun tearDown() {
        database.close()
        runCatching { server.close() }
    }

    @Test
    fun `refreshMonthlyRents guarda en Room y observa por mes y estado`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = monthlyRentsJson(
                    year = 2026,
                    month = 12,
                    count = 2,
                    paidCount = 1,
                    unpaidCount = 1,
                    itemsJson = rentSummaryJson(
                        id = 101,
                        tenantId = 21,
                        tenantName = "Ana",
                        term = 2026120100L,
                        status = "unpaid",
                        remaining = "1600000.00",
                    ) + "," + rentSummaryJson(
                        id = 102,
                        tenantId = 22,
                        tenantName = "Bruno",
                        term = 2026120100L,
                        status = "paid",
                        payment = "1600000.00",
                        remaining = "0.00",
                    ),
                ),
            ),
        )

        val result = repository.refreshMonthlyRents(2026, 12, null)
        assertTrue(result.isSuccess)
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/v1/rents/2026/12", req.target)

        val all = repository.observeMonthlyRents(2026, 12, null).first()
        assertEquals(2, all.size)
        val unpaid = repository.observeMonthlyRents(2026, 12, RentStatus.UNPAID).first()
        assertEquals(listOf("Ana"), unpaid.map { it.tenantName })
    }

    @Test
    fun `pago parcial y pago total actualizan saldo estado y pagos en Room con Idempotency-Key`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    status = "unpaid",
                    grandTotal = "1600000.00",
                    payment = "0.00",
                    remaining = "1600000.00",
                ),
            ),
        )
        assertTrue(repository.refreshRentDetail(21, 2026120100L).isSuccess)
        server.takeRequest()

        val partialKey = UUID.randomUUID().toString()
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    status = "partially_paid",
                    grandTotal = "1600000.00",
                    payment = "600000.00",
                    remaining = "1000000.00",
                    paymentsJson = """{"id":50,"date":"2026-12-03","amount":"600000.00","payment_type":"transfer","reference":"TRX-1","created_at":"2026-12-03T10:00:00Z","updated_at":"2026-12-03T10:00:00Z"}""",
                    updatedAt = "2026-12-03T10:00:00Z",
                ),
            ),
        )

        val partialResult = repository.recordPayment(
            tenantId = 21,
            term = 2026120100L,
            draft = RentPaymentDraft(
                amount = "600000.00",
                date = "2026-12-03",
                paymentType = PaymentType.TRANSFER,
                reference = "TRX-1",
            ),
            idempotencyKey = partialKey,
        )
        assertTrue(partialResult.isSuccess)

        val partialReq = server.takeRequest()
        assertEquals("POST", partialReq.method)
        assertEquals("/api/v1/rents/tenant/21/2026120100/payments", partialReq.target)
        assertEquals(partialKey, partialReq.headers["Idempotency-Key"])
        assertTrue(partialReq.bodyText().contains("\"600000.00\""))

        val afterPartial = repository.observeRentDetail(21, 2026120100L).first()
        assertNotNull(afterPartial)
        assertEquals(RentStatus.PARTIALLY_PAID, afterPartial?.status)
        assertEquals(BigDecimal("600000.00"), afterPartial?.total?.payment)
        assertEquals(BigDecimal("1000000.00"), afterPartial?.total?.remaining)
        assertEquals(1, afterPartial?.payments?.size)

        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    status = "paid",
                    grandTotal = "1600000.00",
                    payment = "1600000.00",
                    remaining = "0.00",
                    paymentsJson = """{"id":50,"date":"2026-12-03","amount":"600000.00","payment_type":"transfer","reference":"TRX-1"},{"id":51,"date":"2026-12-05","amount":"1000000.00","payment_type":"cash","reference":null}""",
                    updatedAt = "2026-12-05T10:00:00Z",
                ),
            ),
        )

        val fullResult = repository.recordPayment(
            tenantId = 21,
            term = 2026120100L,
            draft = RentPaymentDraft(
                amount = "1000000.00",
                date = "2026-12-05",
                paymentType = PaymentType.CASH,
            ),
        )
        assertTrue(fullResult.isSuccess)
        val fullReq = server.takeRequest()
        assertFalse(fullReq.headers["Idempotency-Key"].isNullOrBlank())

        val afterFull = repository.observeRentDetail(21, 2026120100L).first()
        assertEquals(RentStatus.PAID, afterFull?.status)
        assertEquals(BigDecimal("1600000.00"), afterFull?.total?.payment)
        assertEquals(BigDecimal("0.00"), afterFull?.total?.remaining)
        assertEquals(2, afterFull?.payments?.size)
        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH).let { it - 1L })
    }

    @Test
    fun `registro de pago offline bloquea explicitamente sin hacer HTTP ni encolar`() = runBlocking {
        networkMonitor.setOnline(false)

        val result = repository.recordPayment(
            tenantId = 21,
            term = 2026120100L,
            draft = RentPaymentDraft(
                amount = "500000.00",
                date = "2026-12-03",
                paymentType = PaymentType.TRANSFER,
            ),
        )

        assertTrue(result.isFailure)
        val failure = result.exceptionOrNull() as ApiFailure.Validation
        assertEquals(DefaultRentRepository.OFFLINE_PAYMENT_CODE, failure.code)
        assertEquals(DefaultRentRepository.OFFLINE_PAYMENT_MESSAGE, failure.detail)
        assertEquals(0, server.requestCount)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    @Test
    fun `pago con metodo custom tolera payment_type nulo en la respuesta`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    status = "partially_paid",
                    grandTotal = "1600000.00",
                    payment = "600000.00",
                    remaining = "1000000.00",
                    paymentsJson = rentPaymentJson(
                        id = 50,
                        paymentType = null,
                        paymentMethod = "alias_sipap",
                        paymentMethodLabel = "Alias SIPAP",
                    ),
                    updatedAt = "2026-12-03T10:00:00Z",
                ),
            ),
        )

        val result = repository.recordPayment(
            tenantId = 21,
            term = 2026120100L,
            draft = RentPaymentDraft(
                amount = "600000.00",
                date = "2026-12-03",
                paymentType = PaymentType.OTHER,
                paymentMethod = "alias_sipap",
            ),
        )

        assertTrue(result.isSuccess)
        val request = server.takeRequest()
        assertTrue(request.bodyText().contains("\"payment_method\":\"alias_sipap\""))
        val payment = result.getOrThrow().payments.single()
        assertEquals(PaymentType.OTHER, payment.paymentType)
        assertEquals("alias_sipap", payment.paymentMethodCode)
        assertEquals("Alias SIPAP", payment.paymentMethodLabel)
        val stored = database.rentDao().paymentsFor(101).single()
        assertEquals("other", stored.paymentType)
        assertEquals("alias_sipap", stored.paymentMethod)
    }

    @Test
    fun `applyPull sincroniza alquileres y borra removed_rent_ids`() = runBlocking {
        val response = testJson.decodeFromString<SyncPullResponseDto>(
            com.deptos.android.testing.syncPullJson(
                serverTime = "2026-12-06T12:00:00Z",
                rentsJson = rentSummaryJson(id = 101, tenantId = 21, tenantName = "Ana") + "," +
                    rentSummaryJson(id = 102, tenantId = 22, tenantName = "Bruno"),
            ),
        )
        assertTrue(repository.applyPull(response, tokens.sessionId, syncState.generation()).isSuccess)
        assertEquals(2, database.rentDao().all().size)
        assertEquals("2026-12-06T12:00:00Z", syncState.lastSyncAt(SyncEntityType.RENT))

        val deleteResponse = testJson.decodeFromString<SyncPullResponseDto>(
            com.deptos.android.testing.syncPullJson(
                serverTime = "2026-12-07T12:00:00Z",
                removedRentIds = listOf(102),
            ),
        )
        assertTrue(repository.applyPull(deleteResponse, tokens.sessionId, syncState.generation()).isSuccess)
        assertNotNull(database.rentDao().byId(101))
        assertNull(database.rentDao().byId(102))
    }

    @Test
    fun `ajustes manuales online envian PATCH con Idempotency-Key y actualizan Room`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    grandTotal = "1600000.00",
                    remaining = "1600000.00",
                ),
            ),
        )
        assertTrue(repository.refreshRentDetail(21, 2026120100L).isSuccess)
        server.takeRequest()

        val key = UUID.randomUUID().toString()
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = rentDetailJson(
                    id = 101,
                    tenantId = 21,
                    term = 2026120100L,
                    status = "unpaid",
                    debts = "250000.00",
                    discount = "50000.00",
                    grandTotal = "1800000.00",
                    remaining = "1800000.00",
                    debtsJson = """{"id":301,"kind":"debt","source":"manual","description":"Mora","amount":"250000.00","property_id":null,"created_at":"2026-12-03T10:00:00Z"}""",
                    discountsJson = """{"id":302,"kind":"discount","source":"manual","description":"Bonificación","amount":"50000.00","property_id":null,"created_at":"2026-12-03T10:00:00Z"}""",
                    updatedAt = "2026-12-03T10:00:00Z",
                ),
            ),
        )

        val result = repository.adjustRent(
            tenantId = 21,
            term = 2026120100L,
            draft = RentAdjustmentsDraft(
                debts = listOf(RentAdjustmentDraft(description = "Mora", amount = "250000.00")),
                discounts = listOf(RentAdjustmentDraft(description = "Bonificación", amount = "50000.00")),
            ),
            idempotencyKey = key,
        )
        assertTrue(result.isSuccess)

        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/v1/rents/tenant/21/2026120100/adjustments", req.target)
        assertEquals(key, req.headers["Idempotency-Key"])
        assertTrue(req.bodyText().contains("\"Mora\""))
        assertTrue(req.bodyText().contains("\"250000.00\""))
        assertTrue(req.bodyText().contains("\"Bonificación\""))
        assertTrue(req.bodyText().contains("\"50000.00\""))

        val updated = repository.observeRentDetail(21, 2026120100L).first()
        assertNotNull(updated)
        assertEquals(BigDecimal("250000.00"), updated?.total?.debts)
        assertEquals(BigDecimal("50000.00"), updated?.total?.discount)
        assertEquals(BigDecimal("1800000.00"), updated?.total?.grandTotal)
        assertEquals(1, updated?.debts?.size)
        assertEquals(RentLineSource.MANUAL, updated?.debts?.single()?.source)
        assertEquals("Mora", updated?.debts?.single()?.description)
        assertEquals(1, updated?.discounts?.size)
        assertEquals(RentLineSource.MANUAL, updated?.discounts?.single()?.source)
        assertEquals(1L, database.localMetaDao().current(LocalMetaKeys.RENT_ONLINE_EPOCH))
    }

    @Test
    fun `ajustes manuales offline bloquean explicitamente sin hacer HTTP ni encolar`() = runBlocking {
        networkMonitor.setOnline(false)

        val result = repository.adjustRent(
            tenantId = 21,
            term = 2026120100L,
            draft = RentAdjustmentsDraft(
                debts = listOf(RentAdjustmentDraft(description = "Mora", amount = "100000.00")),
                discounts = emptyList(),
            ),
        )

        assertTrue(result.isFailure)
        val failure = result.exceptionOrNull() as ApiFailure.Validation
        assertEquals(DefaultRentRepository.OFFLINE_ADJUSTMENT_CODE, failure.code)
        assertEquals(DefaultRentRepository.OFFLINE_ADJUSTMENT_MESSAGE, failure.detail)
        assertEquals(0, server.requestCount)
        assertTrue(database.pendingSyncOpDao().allFifo().isEmpty())
    }

    private fun assertFalse(condition: Boolean) = org.junit.Assert.assertFalse(condition)
}
