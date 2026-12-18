package com.deptos.android.feature.tenants

import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeDocumentRepository
import com.deptos.android.testing.FakeEmailRepository
import com.deptos.android.testing.FakeLeaseRepository
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.FakePaymentMethodRepository
import com.deptos.android.testing.FakePdfRepository
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeTemplateRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleProperty
import com.deptos.android.testing.sampleTenant
import com.deptos.android.testing.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TenantsDepositMethodViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `catalogo de metodos activos se observa y el deposito con metodo custom lo envia`() = runTest {
        val tenants = FakeTenantRepository(
            listOf(sampleTenant(localId = "t1", serverId = 21, depositBalance = "0.00")),
        )
        val methods = FakePaymentMethodRepository(
            listOf(
                PaymentMethod(id = 1, code = "transfer", name = "Transferencia", isStandard = true, active = true),
                PaymentMethod(id = 2, code = "alias_sipap", name = "Alias SIPAP", isStandard = false, active = true),
                PaymentMethod(id = 3, code = "inactivo", name = "Inactivo", isStandard = false, active = false),
            ),
        )
        val vm = TenantsViewModel(
            repository = tenants,
            leaseRepository = FakeLeaseRepository(listOf(sampleLease(serverId = 3, name = "Mensual"))),
            propertyRepository = FakePropertyRepository(listOf(sampleProperty(serverId = 5, name = "Depto Centro"))),
            realmRepository = FakeRealmRepository(),
            pdfRepository = FakePdfRepository(),
            emailRepository = FakeEmailRepository(),
            templateRepository = FakeTemplateRepository(),
            documentRepository = FakeDocumentRepository(),
            paymentMethodRepository = methods,
            networkMonitor = FakeNetworkMonitor(true),
            auth = FakeAuthGateway(initialState = SessionState.LoggedIn(ownerUser())),
            savedStateHandle = SavedStateHandle(),
            json = testJson,
        )

        assertEquals(
            listOf("transfer", "alias_sipap"),
            vm.uiState.value.paymentMethods.map { it.code },
        )

        vm.addDeposit(
            tenantLocalId = "t1",
            draft = SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "1500000.00",
                date = "2026-12-03",
                paymentType = PaymentType.OTHER,
                paymentMethod = "alias_sipap",
                reference = "DEP-1",
            ),
        )

        assertEquals(1, tenants.deposits.size)
        assertEquals("alias_sipap", tenants.deposits.single().second.paymentMethod)
        assertEquals("t1", tenants.deposits.single().first)
    }
}
