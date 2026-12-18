package com.deptos.android.feature.rents

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.datastore.RentPeriodFilter
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.FakePaymentMethodRepository
import com.deptos.android.testing.FakePdfRepository
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeRentRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.MemoryRentFilterStorage
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleRentDetail
import com.deptos.android.testing.sampleRentSummary
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RentsPaymentMethodViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun rentRepository(): FakeRentRepository {
        val summary = sampleRentSummary(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            remaining = BigDecimal("1600000.00"),
        )
        val detail = sampleRentDetail(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            grandTotal = BigDecimal("1600000.00"),
            remaining = BigDecimal("1600000.00"),
        )
        return FakeRentRepository(
            initialSummaries = listOf(summary),
            initialDetails = listOf(detail),
        )
    }

    private fun methodRepository() = FakePaymentMethodRepository(
        listOf(
            PaymentMethod(id = 1, code = "transfer", name = "Transferencia", isStandard = true, active = true),
            PaymentMethod(id = 2, code = "alias_sipap", name = "Alias SIPAP", isStandard = false, active = true),
            PaymentMethod(id = 3, code = "viejito", name = "Viejito", isStandard = false, active = false),
        ),
    )

    private fun viewModel(
        repository: FakeRentRepository,
        methods: FakePaymentMethodRepository,
    ) = RentsViewModel(
        repository = repository,
        realmRepository = FakeRealmRepository(),
        pdfRepository = FakePdfRepository(),
        tenantRepository = FakeTenantRepository(),
        propertyRepository = FakePropertyRepository(),
        paymentMethodRepository = methods,
        rentFilterStorage = MemoryRentFilterStorage(RentPeriodFilter(2026, 12)),
        networkMonitor = FakeNetworkMonitor(true),
        auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser())),
        savedStateHandle = SavedStateHandle(),
    )

    @Test
    fun `metodo custom elegido envia payment_method y metodo estandar envia payment_type`() = runTest {
        val repository = rentRepository()
        val methods = methodRepository()
        val vm = viewModel(repository, methods)
        vm.openDetail(21, 2026120100L)
        vm.openPaymentDialog()

        assertEquals(
            listOf("transfer", "alias_sipap"),
            vm.uiState.value.paymentMethods.map { it.code },
        )

        vm.onPaymentMethodSelect("alias_sipap")
        assertEquals("alias_sipap", vm.uiState.value.paymentMethod)
        vm.onPaymentMethodSelect("transfer")
        assertNull(vm.uiState.value.paymentMethod)
        assertEquals(PaymentType.TRANSFER, vm.uiState.value.paymentType)

        vm.onPaymentMethodSelect("alias_sipap")
        vm.onPaymentAmountChange("600000.00")
        vm.onPaymentDateChange("2026-12-04")
        vm.submitPayment()

        assertEquals(1, repository.recordedPayments.size)
        val customDraft = repository.recordedPayments.single().third
        assertEquals("alias_sipap", customDraft.paymentMethod)

        vm.openPaymentDialog()
        vm.onPaymentAmountChange("500000.00")
        vm.onPaymentDateChange("2026-12-05")
        vm.onPaymentTypeChange(PaymentType.CASH)
        vm.submitPayment()

        assertEquals(2, repository.recordedPayments.size)
        val standardDraft = repository.recordedPayments.last().third
        assertNull(standardDraft.paymentMethod)
        assertEquals(PaymentType.CASH, standardDraft.paymentType)
    }

    @Test
    fun `alta rapida crea metodo custom via API y lo deja seleccionado`() = runTest {
        val repository = rentRepository()
        val methods = methodRepository()
        val vm = viewModel(repository, methods)
        vm.openDetail(21, 2026120100L)
        vm.openPaymentDialog()

        vm.openNewPaymentMethod()
        assertTrue(vm.uiState.value.newPaymentMethodVisible)
        vm.createPaymentMethod()
        assertTrue(vm.uiState.value.newPaymentMethodError)
        assertTrue(methods.created.isEmpty())

        vm.onNewPaymentMethodNameChange("QR Banco")
        vm.createPaymentMethod()

        assertEquals(listOf("QR Banco" to null), methods.created)
        assertEquals("qr_banco", vm.uiState.value.paymentMethod)
        assertTrue(vm.uiState.value.paymentMethods.any { it.code == "qr_banco" && it.name == "QR Banco" })
        assertTrue(!vm.uiState.value.newPaymentMethodVisible)

        vm.onPaymentAmountChange("600000.00")
        vm.onPaymentDateChange("2026-12-04")
        vm.submitPayment()
        assertEquals("qr_banco", repository.recordedPayments.single().third.paymentMethod)
    }

    @Test
    fun `detalle muestra method label y receipt label recibidos`() = runTest {
        val detail = sampleRentDetail(
            id = 101,
            tenantId = 21,
            term = 2026120100L,
            payments = listOf(
                RentPayment(
                    id = 50,
                    date = "2026-12-03",
                    amount = BigDecimal("600000.00"),
                    paymentType = PaymentType.OTHER,
                    paymentMethodCode = "alias_sipap",
                    paymentMethodLabel = "Alias SIPAP",
                    receiptSeriesId = 3,
                    receiptNumber = 10,
                    receiptPrefix = "R",
                    receiptLabel = "R-000010",
                ),
            ),
        )
        val repository = FakeRentRepository(initialDetails = listOf(detail))
        val vm = viewModel(repository, methodRepository())

        vm.openDetail(21, 2026120100L)

        val payment = vm.uiState.value.detail?.payments?.single()
        assertEquals("Alias SIPAP", payment?.paymentMethodLabel)
        assertEquals("R-000010", payment?.receiptLabel)
    }
}
