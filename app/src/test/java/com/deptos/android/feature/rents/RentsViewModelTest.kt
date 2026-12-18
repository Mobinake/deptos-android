package com.deptos.android.feature.rents

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.deptos.android.core.datastore.RentPeriodFilter
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.data.repository.DefaultRentRepository
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineKind
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.TenantProperty
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.FakePdfRepository
import com.deptos.android.testing.FakePaymentMethodRepository
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeRentRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.MemoryRentFilterStorage
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleOrganization
import com.deptos.android.testing.sampleProperty
import com.deptos.android.testing.sampleRentDetail
import com.deptos.android.testing.sampleRentSummary
import com.deptos.android.testing.sampleTenant
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RentsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        repository: FakeRentRepository,
        realmRepository: FakeRealmRepository = FakeRealmRepository(),
        filterStorage: MemoryRentFilterStorage = MemoryRentFilterStorage(),
        networkMonitor: FakeNetworkMonitor = FakeNetworkMonitor(true),
        sessionState: SessionState = SessionState.LoggedIn(ownerUser()),
        handle: SavedStateHandle = SavedStateHandle(),
        tenantRepository: FakeTenantRepository = FakeTenantRepository(),
        propertyRepository: FakePropertyRepository = FakePropertyRepository(),
    ): RentsViewModel = RentsViewModel(
        repository = repository,
        realmRepository = realmRepository,
        pdfRepository = FakePdfRepository(),
        tenantRepository = tenantRepository,
        propertyRepository = propertyRepository,
        paymentMethodRepository = FakePaymentMethodRepository(),
        rentFilterStorage = filterStorage,
        networkMonitor = networkMonitor,
        auth = FakeAuthGateway(initialState = sessionState),
        savedStateHandle = handle,
    )

    @Test
    fun `observa alquileres calcula totales BigDecimal en moneda del realm y filtra por estado`() = runTest {
        val repository = FakeRentRepository(
            initialSummaries = listOf(
                sampleRentSummary(
                    id = 1,
                    tenantId = 21,
                    tenantName = "Ana",
                    term = 2026120100L,
                    grandTotal = BigDecimal("1600000.00"),
                    payment = BigDecimal("1600000.00"),
                    remaining = BigDecimal("0.00"),
                    status = RentStatus.PAID,
                ),
                sampleRentSummary(
                    id = 2,
                    tenantId = 22,
                    tenantName = "Bruno",
                    term = 2026120100L,
                    grandTotal = BigDecimal("1000000.00"),
                    payment = BigDecimal("400000.00"),
                    remaining = BigDecimal("600000.00"),
                    status = RentStatus.PARTIALLY_PAID,
                ),
            ),
        )
        val filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12))
        val realmRepo = FakeRealmRepository(
            organization = sampleOrganization().copy(currency = "USD", currencySymbol = "$"),
        )
        val vm = createViewModel(
            repository = repository,
            realmRepository = realmRepo,
            filterStorage = filterStorage,
        )

        vm.uiState.test {
            val state = awaitItem()
            assertEquals(2026, state.year)
            assertEquals(12, state.month)
            assertEquals("$", state.currencySymbol)
            assertEquals(2, state.totals.count)
            assertEquals(1, state.totals.paidCount)
            assertEquals(1, state.totals.partiallyPaidCount)
            assertEquals(BigDecimal("2600000.00"), state.totals.grandTotal)
            assertEquals(BigDecimal("2000000.00"), state.totals.payment)
            assertEquals(BigDecimal("600000.00"), state.totals.remaining)
        }

        vm.onStatusFilterChange(RentStatus.PARTIALLY_PAID)
        assertEquals(listOf("Bruno"), vm.uiState.value.rents.map { it.tenantName })
        assertEquals(1, vm.uiState.value.totals.count)
    }

    @Test
    fun `filtro anio mes y estado sobreviven Process Death en SavedStateHandle y DataStore`() = runTest {
        val repository = FakeRentRepository(
            initialSummaries = listOf(
                sampleRentSummary(id = 1, term = 2026110100L, tenantName = "Noviembre", status = RentStatus.UNPAID),
                sampleRentSummary(id = 2, term = 2026120100L, tenantName = "Diciembre", status = RentStatus.PAID),
            ),
        )
        val filterStorage = MemoryRentFilterStorage()
        val handle = SavedStateHandle()
        val first = createViewModel(
            repository = repository,
            filterStorage = filterStorage,
            handle = handle,
        )

        first.selectPeriod(2026, 11)
        first.onStatusFilterChange(RentStatus.UNPAID)
        assertEquals(RentPeriodFilter(2026, 11), filterStorage.read())
        assertEquals(listOf("Noviembre"), first.uiState.value.rents.map { it.tenantName })

        // Simula Process Death conservando SavedStateHandle
        val recreatedFromHandle = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(),
            handle = handle,
        )
        assertEquals(2026, recreatedFromHandle.uiState.value.year)
        assertEquals(11, recreatedFromHandle.uiState.value.month)
        assertEquals(RentStatus.UNPAID, recreatedFromHandle.uiState.value.statusFilter)
        assertEquals(listOf("Noviembre"), recreatedFromHandle.uiState.value.rents.map { it.tenantName })

        // Simula inicio limpio con SavedStateHandle vacío restaurando desde DataStore
        val restoredFromDataStore = createViewModel(
            repository = repository,
            filterStorage = filterStorage,
            handle = SavedStateHandle(),
        )
        assertEquals(2026, restoredFromDataStore.uiState.value.year)
        assertEquals(11, restoredFromDataStore.uiState.value.month)
    }

    @Test
    fun `registro de pago online envia Idempotency-Key y actualiza saldo y offline bloquea explicitamente`() = runTest {
        val summary = sampleRentSummary(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("0.00"),
            remaining = BigDecimal("1600000.00"),
            status = RentStatus.UNPAID,
        )
        val detail = sampleRentDetail(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("0.00"),
            remaining = BigDecimal("1600000.00"),
            status = RentStatus.UNPAID,
        )
        val repository = FakeRentRepository(
            initialSummaries = listOf(summary),
            initialDetails = listOf(detail),
        )
        val networkMonitor = FakeNetworkMonitor(initialOnline = true)
        val filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12))
        val vm = createViewModel(
            repository = repository,
            filterStorage = filterStorage,
            networkMonitor = networkMonitor,
        )

        vm.openDetail(21, 2026120100L)
        vm.openPaymentDialog()
        vm.onPaymentAmountChange("600000.00")
        vm.onPaymentDateChange("2026-12-04")
        vm.onPaymentTypeChange(PaymentType.CASH)
        vm.onPaymentReferenceChange("REC-01")

        // Bloqueo offline
        networkMonitor.setOnline(false)
        assertFalse(vm.uiState.value.isOnline)
        vm.submitPayment()
        assertTrue(repository.recordedPayments.isEmpty())
        val offlineError = vm.uiState.value.error as? ApiFailure.Validation
        assertNotNull(offlineError)
        assertEquals(DefaultRentRepository.OFFLINE_PAYMENT_CODE, offlineError?.code)

        // Vuelve conexión: primer intento falla por 500, segundo reutiliza Idempotency-Key
        networkMonitor.setOnline(true)
        repository.recordPaymentResult = Result.failure(ApiFailure.Server(503, "Temporal"))
        vm.submitPayment()
        assertEquals(1, repository.recordedPaymentKeys.size)
        val firstKey = repository.recordedPaymentKeys.first()
        assertFalse(firstKey.isNullOrBlank())

        repository.recordPaymentResult = null
        vm.submitPayment()
        assertEquals(2, repository.recordedPaymentKeys.size)
        assertEquals(firstKey, repository.recordedPaymentKeys[1])
        assertFalse(vm.uiState.value.paymentDialogVisible)
        assertTrue(vm.uiState.value.paymentSaved)
        vm.consumePaymentSaved()
        assertFalse(vm.uiState.value.paymentSaved)
        assertEquals(RentStatus.PARTIALLY_PAID, vm.uiState.value.detail?.status)
        assertEquals(BigDecimal("1000000.00"), vm.uiState.value.detail?.total?.remaining)
        assertTrue(repository.tenantRefreshes.contains(21))

        // Nuevo pago por el saldo restante genera una clave distinta
        vm.openPaymentDialog()
        vm.fillRemainingAmount()
        assertEquals("1000000.00", vm.uiState.value.paymentAmount)
        vm.submitPayment()
        assertEquals(3, repository.recordedPaymentKeys.size)
        assertNotEquals(firstKey, repository.recordedPaymentKeys[2])
        assertEquals(RentStatus.PAID, vm.uiState.value.detail?.status)
        assertEquals(BigDecimal("0.00"), vm.uiState.value.detail?.total?.remaining)
    }

    @Test
    fun `cobro rapido abre detalle con saldo pendiente prellenado y bloquea pagos ya cubiertos`() = runTest {
        val summary = sampleRentSummary(
            id = 201,
            tenantId = 31,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("400000.00"),
            remaining = BigDecimal("1200000.00"),
            status = RentStatus.PARTIALLY_PAID,
        )
        val detail = sampleRentDetail(
            id = 201,
            tenantId = 31,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("400000.00"),
            remaining = BigDecimal("1200000.00"),
            status = RentStatus.PARTIALLY_PAID,
        )
        val repository = FakeRentRepository(
            initialSummaries = listOf(summary),
            initialDetails = listOf(detail),
        )
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
        )

        vm.quickCharge(31, 2026120100L, BigDecimal("1200000.00"))

        val state = vm.uiState.value
        assertEquals(31, state.selectedTenantId)
        assertEquals(2026120100L, state.selectedTerm)
        assertTrue(state.paymentDialogVisible)
        assertEquals("1200000.00", state.paymentAmount)
        assertEquals(PaymentType.TRANSFER, state.paymentType)

        repository.recordPayment(
            tenantId = 31,
            term = 2026120100L,
            draft = com.deptos.android.domain.model.RentPaymentDraft(
                amount = "1200000.00",
                date = "2026-12-05",
                paymentType = PaymentType.CASH,
            ),
            idempotencyKey = "k-201",
        )
        vm.closePaymentDialog()
        vm.openPaymentDialog()
        assertFalse(vm.uiState.value.paymentDialogVisible)

        vm.closeDetail()
        val readOnly = createViewModel(
            repository = repository,
            sessionState = SessionState.LoggedIn(collaboratorUser()),
        )
        readOnly.quickCharge(31, 2026120100L, BigDecimal("100.00"))
        assertNull(readOnly.uiState.value.selectedTenantId)
        assertFalse(readOnly.uiState.value.paymentDialogVisible)
    }

    @Test
    fun `registrar pago con saldo cero no abre el dialogo`() = runTest {
        val detail = sampleRentDetail(
            id = 202,
            tenantId = 32,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("1600000.00"),
            remaining = BigDecimal("0.00"),
            status = RentStatus.PAID,
        )
        val repository = FakeRentRepository(
            initialSummaries = listOf(
                sampleRentSummary(
                    id = 202,
                    tenantId = 32,
                    term = 2026120100L,
                    grandTotal = BigDecimal("1600000.00"),
                    payment = BigDecimal("1600000.00"),
                    remaining = BigDecimal("0.00"),
                    status = RentStatus.PAID,
                ),
            ),
            initialDetails = listOf(detail),
        )
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
        )

        vm.openDetail(32, 2026120100L)
        vm.openPaymentDialog()

        assertFalse(vm.uiState.value.paymentDialogVisible)
        assertTrue(vm.uiState.value.paymentAmount.isEmpty())
    }

    @Test
    fun `navegar al periodo anterior conserva inquilino y sufijo del term`() = runTest {
        val repository = FakeRentRepository(
            initialDetails = listOf(sampleRentDetail(id = 203, tenantId = 33, term = 2026010100L)),
        )
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 1)),
        )

        vm.openDetail(33, 2026010100L)
        vm.openPreviousPeriod()

        assertEquals(33, vm.uiState.value.selectedTenantId)
        assertEquals(2025120100L, vm.uiState.value.selectedTerm)
    }

    @Test
    fun `preview de ajustes recalcula total y pendiente en vivo`() = runTest {
        val detail = sampleRentDetail(
            id = 204,
            tenantId = 34,
            term = 2026120100L,
            grandTotal = BigDecimal("1550000.00"),
            remaining = BigDecimal("1550000.00"),
            debts = listOf(
                RentLineItem(
                    id = 20,
                    kind = RentLineKind.DEBT,
                    source = RentLineSource.CONTRACT,
                    description = "Arrastre",
                    amount = BigDecimal("50000.00"),
                ),
                RentLineItem(
                    id = 21,
                    kind = RentLineKind.DEBT,
                    source = RentLineSource.MANUAL,
                    description = "Cargo previo",
                    amount = BigDecimal("20000.00"),
                ),
            ),
            discounts = listOf(
                RentLineItem(
                    id = 22,
                    kind = RentLineKind.DISCOUNT,
                    source = RentLineSource.CONTRACT,
                    description = "Descuento contrato",
                    amount = BigDecimal("100000.00"),
                ),
                RentLineItem(
                    id = 23,
                    kind = RentLineKind.DISCOUNT,
                    source = RentLineSource.MANUAL,
                    description = "Bonificación previa",
                    amount = BigDecimal("20000.00"),
                ),
            ),
        )
        val repository = FakeRentRepository(
            initialSummaries = listOf(sampleRentSummary(id = 204, tenantId = 34, term = 2026120100L)),
            initialDetails = listOf(detail),
        )
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
        )

        vm.openDetail(34, 2026120100L)
        vm.openAdjustmentsDialog()

        val initialPreview = vm.uiState.value.adjustmentPreview
        assertNotNull(initialPreview)
        assertEquals(BigDecimal("1550000.00"), initialPreview?.currentGrandTotal)
        assertEquals(BigDecimal("1550000.00"), initialPreview?.newGrandTotal)
        assertEquals(BigDecimal("0.00"), initialPreview?.delta)

        vm.onAdjustmentDebtAmountChange(0, "150000.00")

        val preview = vm.uiState.value.adjustmentPreview
        assertEquals(BigDecimal("1680000.00"), preview?.newGrandTotal)
        assertEquals(BigDecimal("130000.00"), preview?.delta)
        assertEquals(BigDecimal("1680000.00"), preview?.newRemaining)
        assertEquals(BigDecimal("1550000.00"), preview?.currentRemaining)
    }

    @Test
    fun `colaborador sin rent_write tiene canWrite en false y no puede abrir pago`() = runTest {
        val repository = FakeRentRepository(initialDetails = listOf(sampleRentDetail()))
        val readOnly = collaboratorUser()
        val vm = createViewModel(
            repository = repository,
            sessionState = SessionState.LoggedIn(readOnly),
        )

        assertFalse(vm.uiState.value.canWrite)
        vm.openDetail(21, 2026120100L)
        vm.openPaymentDialog()
        assertFalse(vm.uiState.value.paymentDialogVisible)

        val writer = UserAccount(
            id = 9,
            email = "writer@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.RENT_VIEW, Permissions.RENT_WRITE),
        )
        val writerVm = createViewModel(
            repository = repository,
            sessionState = SessionState.LoggedIn(writer),
        )
        assertTrue(writerVm.uiState.value.canWrite)
        assertNull(writerVm.uiState.value.error)
    }

    @Test
    fun `ajustes manuales precargan solo manuales validan bloquean offline y reusan Idempotency-Key`() = runTest {
        val detail = sampleRentDetail(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            grandTotal = BigDecimal("1550000.00"),
            remaining = BigDecimal("1550000.00"),
            debts = listOf(
                RentLineItem(
                    id = 10,
                    kind = RentLineKind.DEBT,
                    source = RentLineSource.CONTRACT,
                    description = "Arrastre",
                    amount = BigDecimal("50000.00"),
                ),
                RentLineItem(
                    id = 11,
                    kind = RentLineKind.DEBT,
                    source = RentLineSource.MANUAL,
                    description = "Cargo previo",
                    amount = BigDecimal("20000.00"),
                ),
            ),
            discounts = listOf(
                RentLineItem(
                    id = 12,
                    kind = RentLineKind.DISCOUNT,
                    source = RentLineSource.CONTRACT,
                    description = "Descuento contrato",
                    amount = BigDecimal("100000.00"),
                ),
                RentLineItem(
                    id = 13,
                    kind = RentLineKind.DISCOUNT,
                    source = RentLineSource.MANUAL,
                    description = "Bonificación previa",
                    amount = BigDecimal("20000.00"),
                ),
            ),
        )
        val repository = FakeRentRepository(
            initialSummaries = listOf(sampleRentSummary(id = 101, tenantId = 21, term = 2026120100L)),
            initialDetails = listOf(detail),
        )
        val networkMonitor = FakeNetworkMonitor(initialOnline = true)
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
            networkMonitor = networkMonitor,
        )

        vm.openDetail(21, 2026120100L)
        vm.openAdjustmentsDialog()

        assertTrue(vm.uiState.value.adjustmentsDialogVisible)
        assertEquals(listOf("Cargo previo"), vm.uiState.value.adjustmentDebts.map { it.description })
        assertEquals(listOf("Bonificación previa"), vm.uiState.value.adjustmentDiscounts.map { it.description })

        // Validación local impide envío
        vm.addAdjustmentDebt()
        vm.onAdjustmentDebtDescriptionChange(1, " ")
        vm.onAdjustmentDebtAmountChange(1, "0")
        vm.submitAdjustments()
        assertTrue(repository.adjustedRents.isEmpty())
        assertTrue(vm.uiState.value.adjustmentDebts[1].descriptionError)
        assertTrue(vm.uiState.value.adjustmentDebts[1].amountError)

        vm.onAdjustmentDebtDescriptionChange(1, "Multa")
        vm.onAdjustmentDebtAmountChange(1, "150000.00")

        // Bloqueo offline
        networkMonitor.setOnline(false)
        vm.submitAdjustments()
        assertTrue(repository.adjustedRents.isEmpty())
        val offlineError = vm.uiState.value.error as? ApiFailure.Validation
        assertEquals(DefaultRentRepository.OFFLINE_ADJUSTMENT_CODE, offlineError?.code)

        // Online con reintento reutilizando Idempotency-Key
        networkMonitor.setOnline(true)
        repository.adjustRentResult = Result.failure(ApiFailure.Server(503, "Temporal"))
        vm.submitAdjustments()
        assertEquals(1, repository.adjustedRentKeys.size)
        val firstKey = repository.adjustedRentKeys.first()
        assertFalse(firstKey.isNullOrBlank())

        repository.adjustRentResult = null
        vm.submitAdjustments()
        assertEquals(2, repository.adjustedRentKeys.size)
        assertEquals(firstKey, repository.adjustedRentKeys[1])
        assertFalse(vm.uiState.value.adjustmentsDialogVisible)
        assertTrue(vm.uiState.value.adjustmentsSaved)
        vm.consumeAdjustmentsSaved()
        assertFalse(vm.uiState.value.adjustmentsSaved)
        assertEquals(BigDecimal("220000.00"), vm.uiState.value.detail?.total?.debts)
        assertEquals(BigDecimal("120000.00"), vm.uiState.value.detail?.total?.discount)
        assertTrue(repository.tenantRefreshes.contains(21))
    }

    @Test
    fun `colaborador sin rent_write no puede abrir dialogo de ajustes`() = runTest {
        val repository = FakeRentRepository(initialDetails = listOf(sampleRentDetail()))
        val vm = createViewModel(
            repository = repository,
            sessionState = SessionState.LoggedIn(collaboratorUser()),
        )

        vm.openDetail(21, 2026120100L)
        vm.openAdjustmentsDialog()
        assertFalse(vm.uiState.value.adjustmentsDialogVisible)
        assertTrue(repository.adjustedRents.isEmpty())
    }

    @Test
    fun `meses del selector usan abreviaturas de enero a diciembre`() {
        val expected = listOf(
            "Ene", "Feb", "Mar", "Abr", "May", "Jun",
            "Jul", "Ago", "Sep", "Oct", "Nov", "Dic",
        )

        assertEquals(expected, (1..12).map(::shortMonthLabel))
        assertEquals("13", shortMonthLabel(13))
    }

    @Test
    fun `el dialogo de pago prellena la fecha actual`() = runTest {
        val detail = sampleRentDetail(
            id = 205,
            tenantId = 35,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            payment = BigDecimal("0.00"),
            remaining = BigDecimal("1600000.00"),
            status = RentStatus.UNPAID,
        )
        val repository = FakeRentRepository(initialDetails = listOf(detail))
        val vm = createViewModel(
            repository = repository,
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
        )

        assertEquals(LocalDate.now().toString(), vm.uiState.value.paymentDate)
        vm.openDetail(35, 2026120100L)
        vm.openPaymentDialog()

        assertTrue(vm.uiState.value.paymentDialogVisible)
        assertEquals(LocalDate.now().toString(), vm.uiState.value.paymentDate)
    }

    @Test
    fun `enriquece RentSummary con nombres de departamento y filtra por texto y edificio`() = runTest {
        val buildingA = sampleProperty(localId = "b-a", serverId = 10, name = "Torre Norte", type = PropertyKind.BUILDING)
        val buildingB = sampleProperty(localId = "b-b", serverId = 20, name = "Torre Sur", type = PropertyKind.BUILDING)
        val deptA = sampleProperty(localId = "p-a", serverId = 101, name = "Depto 1A").copy(parentId = 10, floor = "1")
        val deptB = sampleProperty(localId = "p-b", serverId = 201, name = "Depto 2B").copy(parentId = 20, floor = "2")
        val tenantA = sampleTenant(localId = "t-a", serverId = 21, name = "Ana López").copy(
            properties = listOf(TenantProperty(propertyId = 101, rent = "1000000.00")),
        )
        val tenantB = sampleTenant(localId = "t-b", serverId = 22, name = "Bruno Díaz").copy(
            properties = listOf(TenantProperty(propertyId = 201, rent = "1500000.00")),
        )
        val rentA = sampleRentSummary(
            id = 1,
            tenantId = 21,
            tenantName = "Ana López",
            term = 2026120100L,
            grandTotal = BigDecimal("1000000.00"),
            remaining = BigDecimal("1000000.00"),
            status = RentStatus.UNPAID,
        )
        val rentB = sampleRentSummary(
            id = 2,
            tenantId = 22,
            tenantName = "Bruno Díaz",
            term = 2026120100L,
            grandTotal = BigDecimal("1500000.00"),
            remaining = BigDecimal("1500000.00"),
            status = RentStatus.UNPAID,
        )
        val vm = createViewModel(
            repository = FakeRentRepository(initialSummaries = listOf(rentA, rentB)),
            filterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
            tenantRepository = FakeTenantRepository(listOf(tenantA, tenantB)),
            propertyRepository = FakePropertyRepository(listOf(buildingA, buildingB, deptA, deptB)),
        )

        assertEquals(2, vm.uiState.value.buildings.size)
        assertEquals(listOf("Torre Norte · Depto 1A"), vm.uiState.value.rents[0].propertyNames)
        assertEquals(listOf("Torre Sur · Depto 2B"), vm.uiState.value.rents[1].propertyNames)

        vm.onQueryChange("2B")
        assertEquals(listOf(2), vm.uiState.value.rents.map { it.id })
        assertEquals(BigDecimal("1500000.00"), vm.uiState.value.totals.grandTotal)

        vm.onQueryChange("")
        vm.onBuildingFilterChange(10)
        assertEquals(listOf(1), vm.uiState.value.rents.map { it.id })
        assertEquals(BigDecimal("1000000.00"), vm.uiState.value.totals.grandTotal)

        vm.clearFilters()
        assertFalse(vm.uiState.value.hasActiveFilters)
        assertEquals(listOf(1, 2), vm.uiState.value.rents.map { it.id })
    }
}
