package com.deptos.android.feature.tenants

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.session.SessionState
import com.deptos.android.data.repository.DefaultTenantRepository
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.TenantProperty
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeDocumentRepository
import com.deptos.android.testing.FakePaymentMethodRepository
import com.deptos.android.testing.FakeEmailRepository
import com.deptos.android.testing.FakeLeaseRepository
import com.deptos.android.testing.FakeNetworkMonitor
import com.deptos.android.testing.FakePdfRepository
import com.deptos.android.testing.FakePropertyRepository
import com.deptos.android.testing.FakeRealmRepository
import com.deptos.android.testing.FakeTemplateRepository
import com.deptos.android.testing.FakeTenantRepository
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleProperty
import com.deptos.android.testing.sampleTenant
import com.deptos.android.testing.testJson
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TenantsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        repository: FakeTenantRepository,
        state: SessionState = SessionState.LoggedIn(ownerUser()),
        handle: SavedStateHandle = SavedStateHandle(),
        gateway: FakeAuthGateway? = null,
        networkMonitor: FakeNetworkMonitor = FakeNetworkMonitor(true),
        realmRepository: FakeRealmRepository = FakeRealmRepository(),
        propertyRepository: FakePropertyRepository = FakePropertyRepository(
            listOf(sampleProperty(serverId = 5, name = "Depto Centro")),
        ),
    ) = TenantsViewModel(
        repository = repository,
        leaseRepository = FakeLeaseRepository(listOf(sampleLease(serverId = 3, name = "Mensual"))),
        propertyRepository = propertyRepository,
        realmRepository = realmRepository,
        pdfRepository = FakePdfRepository(),
        emailRepository = FakeEmailRepository(),
        templateRepository = FakeTemplateRepository(),
        documentRepository = FakeDocumentRepository(),
        paymentMethodRepository = FakePaymentMethodRepository(),
        networkMonitor = networkMonitor,
        auth = gateway ?: FakeAuthGateway(initialState = state),
        savedStateHandle = handle,
        json = testJson,
    )

    private fun validForm() = TenantForm(
        name = "Inquilino Centro",
        leaseId = "3",
        beginDate = "2026-01-01",
        endDate = "2026-12-31",
        contacts = listOf(TenantContactForm(name = "Contacto Uno", phone1 = "0981")),
        properties = listOf(
            TenantPropertyForm(
                propertyId = "5",
                rent = "1500000.00",
                expenses = listOf(ExpenseForm(title = "Expensas", amount = "100000.00")),
            ),
        ),
    )

    @Test
    fun `observa inquilinos y filtra por busqueda y estado con Turbine`() = runTest {
        val repository = FakeTenantRepository(
            listOf(
                sampleTenant(localId = "t1", name = "Ana Activa", status = TenantStatus.ACTIVE),
                sampleTenant(localId = "t2", name = "Bruno Terminado", status = TenantStatus.TERMINATED),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.uiState.test {
            val state = awaitItem()
            assertFalse(state.loading)
            assertEquals(2, state.tenants.size)
            assertTrue(state.canWrite)
        }

        viewModel.onQueryChange("bruno")
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("bruno", state.query)
            assertEquals(listOf("t2"), state.tenants.map { it.localId })
        }

        viewModel.onQueryChange("")
        viewModel.onStatusFilterChange(TenantStatus.ACTIVE)
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals(TenantStatus.ACTIVE, state.statusFilter)
            assertEquals(listOf("t1"), state.tenants.map { it.localId })
        }
    }

    @Test
    fun `ordena inquilinos y distingue lista vacia de filtros`() = runTest {
        val repository = FakeTenantRepository(
            listOf(
                sampleTenant(localId = "t1", name = "Zoe", endDate = "2026-12-31"),
                sampleTenant(localId = "t2", name = "Ana", endDate = "2026-03-01"),
                sampleTenant(localId = "t3", name = "Beto", endDate = "2026-06-01"),
            ),
        )
        val viewModel = viewModel(repository)

        assertTrue(viewModel.uiState.value.hasAnyData)
        assertEquals(listOf("t2", "t3", "t1"), viewModel.uiState.value.tenants.map { it.localId })

        viewModel.onSortOrderChange(TenantSortOrder.NAME_DESC)
        assertEquals(listOf("t1", "t3", "t2"), viewModel.uiState.value.tenants.map { it.localId })

        viewModel.onSortOrderChange(TenantSortOrder.END_DATE_ASC)
        assertEquals(listOf("t2", "t3", "t1"), viewModel.uiState.value.tenants.map { it.localId })

        viewModel.onQueryChange("no existe")
        assertTrue(viewModel.uiState.value.tenants.isEmpty())
        assertTrue(viewModel.uiState.value.hasAnyData)
        assertTrue(viewModel.uiState.value.hasActiveFilters)

        viewModel.clearFilters()
        assertEquals("", viewModel.uiState.value.query)
        assertNull(viewModel.uiState.value.statusFilter)
        assertEquals(3, viewModel.uiState.value.tenants.size)
    }

    @Test
    fun `sin datos hasAnyData es falso`() = runTest {
        val viewModel = viewModel(FakeTenantRepository())

        assertFalse(viewModel.uiState.value.hasAnyData)
        assertTrue(viewModel.uiState.value.tenants.isEmpty())
    }

    @Test
    fun `validar formulario no llama al repositorio y guardar crea borrador completo`() = runTest {
        val repository = FakeTenantRepository()
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(TenantForm(name = " ", leaseId = "", beginDate = "2026-13-01", endDate = "2026-01-01"))
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        val invalid = viewModel.uiState.value
        assertTrue(invalid.nameError)
        assertTrue(invalid.leaseError)
        assertTrue(invalid.datesError)
        assertTrue(invalid.propertiesError)

        viewModel.onFormChange(validForm())
        viewModel.submit()

        val draft = repository.created.single()
        assertEquals("Inquilino Centro", draft.name)
        assertEquals(3, draft.leaseId)
        assertEquals("2026-01-01", draft.beginDate)
        assertEquals(listOf("Contacto Uno"), draft.contacts.map { it.name })
        assertEquals(listOf(5), draft.properties.map { it.propertyId })
        assertEquals("100000.00", draft.properties.single().expenses.single().amount)
        assertFalse(viewModel.uiState.value.formVisible)
        assertNull(viewModel.uiState.value.editingLocalId)
    }

    @Test
    fun `el formulario sobrevive a process death con SavedStateHandle`() = runTest {
        val repository = FakeTenantRepository()
        val handle = SavedStateHandle()
        val first = viewModel(repository, handle = handle)
        first.openCreateForm()
        first.onFormChange(
            validForm().copy(name = "Borrador", contacts = listOf(TenantContactForm(name = "Contacto"))),
        )

        val recreated = viewModel(repository, handle = handle)

        assertTrue(recreated.uiState.value.formVisible)
        assertEquals("Borrador", recreated.uiState.value.form.name)
        assertEquals("3", recreated.uiState.value.form.leaseId)
        assertEquals(listOf("Contacto"), recreated.uiState.value.form.contacts.map { it.name })
    }

    @Test
    fun `el colaborador sin tenant_write no puede crear ni guardar`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1")))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.openCreateForm()
        viewModel.onFormChange(validForm())
        viewModel.submit()

        assertFalse(viewModel.uiState.value.canWrite)
        assertFalse(viewModel.uiState.value.formVisible)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `detalle permite editar y eliminar inquilino`() = runTest {
        val tenant = sampleTenant(localId = "t1", serverId = 5, name = "Original")
        val repository = FakeTenantRepository(listOf(tenant))
        val viewModel = viewModel(repository)

        viewModel.openDetail("t1")
        assertEquals("Original", viewModel.uiState.value.detail?.name)

        viewModel.openEditForm(tenant)
        assertEquals("Original", viewModel.uiState.value.form.name)
        viewModel.onFormChange(viewModel.uiState.value.form.copy(name = "Renombrado"))
        viewModel.submit()

        assertEquals("t1", repository.updated.single().first)
        assertEquals("Renombrado", repository.updated.single().second.name)
        assertTrue(viewModel.uiState.value.saved)
        viewModel.consumeSaved()
        assertFalse(viewModel.uiState.value.saved)

        viewModel.openDetail("t1")
        viewModel.deleteTenant("t1")

        assertEquals(listOf("t1"), repository.deleted)
        assertNull(viewModel.uiState.value.detailLocalId)
        assertTrue(viewModel.uiState.value.deleted)
        viewModel.consumeDeleted()
        assertFalse(viewModel.uiState.value.deleted)
    }

    @Test
    fun `renovar exige confirmacion y luego llama al repositorio`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21, renewalCount = 0)))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.requestRenew("t1")
        assertEquals("t1", viewModel.uiState.value.pendingRenewLocalId)
        assertTrue(repository.renewed.isEmpty())

        viewModel.confirmRenew()

        assertEquals(listOf("t1"), repository.renewed)
        assertNull(viewModel.uiState.value.pendingRenewLocalId)
        assertFalse(viewModel.uiState.value.renewing)
        assertEquals(1, viewModel.uiState.value.detail?.renewalCount)
        assertTrue(viewModel.uiState.value.renewed)
        viewModel.consumeRenewed()
        assertFalse(viewModel.uiState.value.renewed)
    }

    @Test
    fun `preview de renovacion calcula la nueva fecha de fin segun la plantilla`() = runTest {
        val repository = FakeTenantRepository(
            listOf(sampleTenant(localId = "t1", serverId = 21, endDate = "2026-12-31", leaseId = 3)),
        )
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.requestRenew("t1")

        val preview = viewModel.uiState.value.renewPreview
        assertEquals("2026-12-31", preview?.currentEndDate)
        assertEquals("2027-12-31", preview?.newEndDate)
    }

    @Test
    fun `preview de terminacion refleja deposito y periodos futuros en vivo`() = runTest {
        val tenant = sampleTenant(
            localId = "t1",
            serverId = 21,
            beginDate = "2026-01-01",
            endDate = "2026-12-31",
            depositBalance = "1500000.00",
            deposits = listOf(
                SecurityDeposit(
                    id = 1,
                    kind = SecurityDepositKind.ENTRY,
                    amount = "1500000.00",
                    date = "2026-01-05",
                    paymentType = PaymentType.TRANSFER,
                ),
            ),
        )
        val repository = FakeTenantRepository(listOf(tenant))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")
        viewModel.openTerminateDialog()

        viewModel.onTerminationDateChange("2026-06-15")
        viewModel.onTerminationRefundAmountChange("500000.00")

        val preview = viewModel.uiState.value.terminationPreview
        assertEquals(BigDecimal("1500000.00"), preview?.depositBalance)
        assertEquals(BigDecimal("500000.00"), preview?.refundAmount)
        assertEquals(BigDecimal("1000000.00"), preview?.resultingDepositBalance)
        assertEquals(6, preview?.futurePeriods)

        viewModel.fillFullDepositRefund()
        val fullPreview = viewModel.uiState.value.terminationPreview
        assertEquals(BigDecimal("1500000.00"), fullPreview?.refundAmount)
        assertEquals(BigDecimal("0.00"), fullPreview?.resultingDepositBalance)

        viewModel.onTerminationDateChange("fecha-invalida")
        assertNull(viewModel.uiState.value.terminationPreview?.futurePeriods)
    }

    @Test
    fun `cancelar confirmacion de renovacion no llama al repositorio`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.requestRenew("t1")
        viewModel.cancelRenew()

        assertNull(viewModel.uiState.value.pendingRenewLocalId)
        assertTrue(repository.renewed.isEmpty())
    }

    @Test
    fun `error 409 al renovar queda en el estado`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.renewResult = Result.failure(
            ApiFailure.Conflict("El inquilino está terminado", "TENANT_TERMINATED"),
        )
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.requestRenew("t1")
        viewModel.confirmRenew()

        val error = viewModel.uiState.value.error
        assertTrue(error is ApiFailure.Conflict)
        assertEquals("TENANT_TERMINATED", (error as ApiFailure.Conflict).code)
        assertFalse(viewModel.uiState.value.renewing)
    }

    @Test
    fun `error 409 al agregar deposito queda en el estado y el exito registra borrador`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.addDepositResult = Result.failure(
            ApiFailure.Conflict("El reintegro supera el saldo", "DEPOSIT_REFUND_EXCEEDS_BALANCE"),
        )
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.REFUND,
            amount = "500000.00",
            date = "2026-06-01",
            paymentType = PaymentType.CASH,
        )

        viewModel.addDeposit("t1", draft)

        val error = viewModel.uiState.value.error
        assertTrue(error is ApiFailure.Conflict)
        assertEquals("DEPOSIT_REFUND_EXCEEDS_BALANCE", (error as ApiFailure.Conflict).code)
        assertFalse(viewModel.uiState.value.depositSaving)
        assertFalse(viewModel.uiState.value.depositSaved)
        assertEquals("t1", repository.deposits.single().first)

        repository.addDepositResult = null
        viewModel.clearError()
        viewModel.addDeposit("t1", draft)

        assertNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.depositSaved)
        assertEquals(1, viewModel.uiState.value.detail?.deposits?.size)
        viewModel.consumeDepositSaved()
        assertFalse(viewModel.uiState.value.depositSaved)
    }

    @Test
    fun `deposito con importe o fecha invalidos no llama al repositorio`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.addDeposit(
            "t1",
            SecurityDepositDraft(
                kind = SecurityDepositKind.ENTRY,
                amount = "abc",
                date = "2026-99-99",
                paymentType = PaymentType.CASH,
            ),
        )

        assertTrue(viewModel.uiState.value.error is ApiFailure.Validation)
        assertTrue(repository.deposits.isEmpty())
    }

    @Test
    fun `conflicto de sync se muestra y reintentar lo notifica al repositorio`() = runTest {
        val conflicted = sampleTenant(localId = "t1", syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakeTenantRepository(listOf(conflicted))
        val viewModel = viewModel(repository)

        viewModel.openDetail("t1")
        assertEquals(SyncStatus.FAILED_CONFLICT, viewModel.uiState.value.detail?.syncStatus)

        viewModel.retryConflict("t1")

        assertEquals(listOf("t1"), repository.retried)
        assertEquals(SyncStatus.PENDING_CREATE, viewModel.uiState.value.detail?.syncStatus)
    }

    @Test
    fun `descartar cambio local de inquilino lo delega al repositorio y refresca el estado`() = runTest {
        val conflicted = sampleTenant(
            localId = "t1",
            serverId = 21,
            syncStatus = SyncStatus.FAILED_CONFLICT,
        )
        val repository = FakeTenantRepository(listOf(conflicted))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.discardLocalChange("t1")

        assertEquals(listOf("t1"), repository.discarded)
        assertEquals(SyncStatus.SYNCED, viewModel.uiState.value.detail?.syncStatus)
    }

    @Test
    fun `descartar sin permiso de escritura no llama al repositorio de inquilinos`() = runTest {
        val conflicted = sampleTenant(localId = "t1", serverId = 21, syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakeTenantRepository(listOf(conflicted))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.discardLocalChange("t1")

        assertTrue(repository.discarded.isEmpty())
    }

    @Test
    fun `fallo al descartar cambio local de inquilino queda en el estado`() = runTest {
        val conflicted = sampleTenant(localId = "t1", serverId = 21, syncStatus = SyncStatus.FAILED_CONFLICT)
        val repository = FakeTenantRepository(listOf(conflicted))
        repository.discardResult = Result.failure(ApiFailure.Server(503, "Temporal"))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.discardLocalChange("t1")

        assertTrue(viewModel.uiState.value.error is ApiFailure.Server)
    }

    @Test
    fun `abre el detalle cuando la ruta trae openLocalId`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", name = "Original")))
        val handle = SavedStateHandle(mapOf("openLocalId" to "t1"))

        val viewModel = viewModel(repository, handle = handle)

        assertEquals("t1", viewModel.uiState.value.detailLocalId)
        assertEquals("Original", viewModel.uiState.value.detail?.name)
        assertNull(handle.get<String>("openLocalId"))
    }

    @Test
    fun `abre el detalle cuando la ruta trae openServerId`() = runTest {
        val repository = FakeTenantRepository(
            listOf(sampleTenant(localId = "t1", serverId = 21, name = "Original")),
        )
        val handle = SavedStateHandle(mapOf("openLocalId" to "remote-21", "openServerId" to 21))

        val viewModel = viewModel(repository, handle = handle)

        assertEquals("t1", viewModel.uiState.value.detailLocalId)
        assertEquals("Original", viewModel.uiState.value.detail?.name)
        assertNull(handle.get<Int>("openServerId"))
    }

    @Test
    fun `reintento de deposito reusa la misma key y cambia al cambiar el borrador`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.addDepositResult = Result.failure(
            ApiFailure.Network(java.io.IOException("sin red")),
        )
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "100000.00",
            date = "2026-01-05",
            paymentType = PaymentType.CASH,
        )

        viewModel.addDeposit("t1", draft)
        viewModel.addDeposit("t1", draft)

        assertEquals(2, repository.depositKeys.size)
        val firstKey = repository.depositKeys[0]
        assertTrue(!firstKey.isNullOrBlank())
        assertEquals(firstKey, repository.depositKeys[1])

        repository.addDepositResult = null
        viewModel.addDeposit("t1", draft)
        assertEquals(firstKey, repository.depositKeys[2])

        viewModel.addDeposit("t1", draft.copy(amount = "200000.00"))
        assertTrue(repository.depositKeys[3] != firstKey)
    }

    @Test
    fun `key de deposito sobrevive process death y usa monto canonico`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.addDepositResult = Result.failure(
            ApiFailure.Network(java.io.IOException("sin red")),
        )
        val handle = SavedStateHandle(mapOf("tenant_detail_local_id" to "t1"))
        val first = viewModel(repository, handle = handle)
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "50.0",
            date = "2026-01-05",
            paymentType = PaymentType.CASH,
        )

        first.addDeposit("t1", draft)
        val firstKey = repository.depositKeys[0]
        assertTrue(!firstKey.isNullOrBlank())

        val recreated = viewModel(repository, handle = handle)
        recreated.addDeposit("t1", draft.copy(amount = "50.00"))
        assertEquals(2, repository.depositKeys.size)
        assertEquals(firstKey, repository.depositKeys[1])

        repository.addDepositResult = null
        recreated.addDeposit("t1", draft.copy(amount = "50.00"))
        assertEquals(firstKey, repository.depositKeys[2])

        recreated.addDeposit("t1", draft.copy(amount = "50.00"))
        assertTrue(repository.depositKeys[3] != firstKey)
    }

    @Test
    fun `cambiar de inquilino limpia la key de deposito guardada`() = runTest {
        val repository = FakeTenantRepository(
            listOf(
                sampleTenant(localId = "t1", serverId = 21),
                sampleTenant(localId = "t2", serverId = 22),
            ),
        )
        repository.addDepositResult = Result.failure(
            ApiFailure.Network(java.io.IOException("sin red")),
        )
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")
        val draft = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "50.00",
            date = "2026-01-05",
            paymentType = PaymentType.CASH,
        )

        viewModel.addDeposit("t1", draft)
        val firstKey = repository.depositKeys[0]
        viewModel.openDetail("t2")
        viewModel.addDeposit("t2", draft)
        assertEquals(2, repository.depositKeys.size)
        assertTrue(repository.depositKeys[1] != firstKey)
    }

    @Test
    fun `fechas anidadas invalidas impiden guardar el inquilino`() = runTest {
        val repository = FakeTenantRepository()
        val viewModel = viewModel(repository)
        viewModel.openCreateForm()
        viewModel.onFormChange(
            validForm().copy(
                properties = listOf(
                    TenantPropertyForm(
                        propertyId = "5",
                        rent = "1500000.00",
                        entryDate = "2026-02-30",
                        exitDate = "2026-12-31",
                        expenses = listOf(
                            ExpenseForm(
                                title = "Expensas",
                                amount = "100000.00",
                                beginDate = "2026-13-01",
                            ),
                        ),
                    ),
                ),
            ),
        )

        viewModel.submit()

        assertTrue(viewModel.uiState.value.propertyRentError)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun `reintento de renovacion tras error de red vuelve a llamar al repositorio`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.renewResult = Result.failure(ApiFailure.Network(java.io.IOException("sin red")))
        val viewModel = viewModel(repository)
        viewModel.openDetail("t1")

        viewModel.requestRenew("t1")
        viewModel.confirmRenew()
        assertTrue(viewModel.uiState.value.error is ApiFailure.Network)

        viewModel.requestRenew("t1")
        viewModel.confirmRenew()

        assertEquals(listOf("t1", "t1"), repository.renewed)

        repository.renewResult = null
        viewModel.requestRenew("t1")
        viewModel.confirmRenew()

        assertEquals(3, repository.renewed.size)
        assertNull(viewModel.uiState.value.error)
        assertEquals(1, viewModel.uiState.value.detail?.renewalCount)
    }

    @Test
    fun `canWrite se actualiza cuando cambia el estado de auth`() = runTest {
        val repository = FakeTenantRepository()
        val gateway = FakeAuthGateway(initialState = SessionState.LoggedIn(collaboratorUser()))
        val viewModel = viewModel(repository, gateway = gateway)
        assertFalse(viewModel.uiState.value.canWrite)

        gateway.setState(SessionState.LoggedIn(ownerUser()))
        assertTrue(viewModel.uiState.value.canWrite)

        gateway.setState(SessionState.LoggedOut)
        assertFalse(viewModel.uiState.value.canWrite)
    }

    @Test
    fun `terminar contrato solo aplica a activos valida bloquea offline y muestra liquidacion final`() = runTest {
        val activeTenant = sampleTenant(
            localId = "t1",
            serverId = 21,
            beginDate = "2026-01-01",
            endDate = "2026-12-31",
            depositBalance = "1500000.00",
            deposits = listOf(
                SecurityDeposit(
                    id = 1,
                    kind = SecurityDepositKind.ENTRY,
                    amount = "1500000.00",
                    date = "2026-01-05",
                    paymentType = PaymentType.TRANSFER,
                ),
            ),
        )
        val terminatedTenant = sampleTenant(
            localId = "t2",
            serverId = 22,
            status = TenantStatus.TERMINATED,
        )
        val repository = FakeTenantRepository(listOf(activeTenant, terminatedTenant))
        val networkMonitor = FakeNetworkMonitor(initialOnline = true)
        val viewModel = viewModel(repository, networkMonitor = networkMonitor)

        // Contrato ya terminado no abre flujo
        viewModel.openDetail("t2")
        viewModel.openTerminateDialog()
        assertFalse(viewModel.uiState.value.terminateDialogVisible)

        // Contrato activo abre flujo guiado
        viewModel.openDetail("t1")
        viewModel.openTerminateDialog()
        assertTrue(viewModel.uiState.value.terminateDialogVisible)

        // Validación impide fecha anterior a begin_date o importe inválido
        viewModel.onTerminationDateChange("2025-12-31")
        viewModel.onTerminationRefundAmountChange("-10")
        viewModel.submitTermination()
        assertTrue(viewModel.uiState.value.terminationDateError)
        assertTrue(viewModel.uiState.value.terminationRefundAmountError)
        assertTrue(repository.terminated.isEmpty())

        viewModel.onTerminationDateChange("2026-06-15")
        viewModel.fillFullDepositRefund()
        assertEquals("1500000.00", viewModel.uiState.value.terminationRefundAmount)
        viewModel.onTerminationRefundPaymentTypeChange(PaymentType.CASH)
        viewModel.onTerminationRefundReferenceChange("LIQ-1")
        viewModel.onTerminationNotesChange("Entrega de llaves")

        // Bloqueo offline
        networkMonitor.setOnline(false)
        assertFalse(viewModel.uiState.value.isOnline)
        viewModel.submitTermination()
        assertTrue(repository.terminated.isEmpty())
        val offlineError = viewModel.uiState.value.error as? ApiFailure.Validation
        assertEquals(DefaultTenantRepository.OFFLINE_TERMINATE_CODE, offlineError?.code)

        // Online con reintento reutilizando Idempotency-Key
        networkMonitor.setOnline(true)
        repository.terminateResult = Result.failure(ApiFailure.Server(503, "Temporal"))
        viewModel.submitTermination()
        assertEquals(1, repository.terminateKeys.size)
        val firstKey = repository.terminateKeys.first()
        assertTrue(!firstKey.isNullOrBlank())

        repository.terminateResult = null
        viewModel.submitTermination()
        assertEquals(2, repository.terminateKeys.size)
        assertEquals(firstKey, repository.terminateKeys[1])
        assertFalse(viewModel.uiState.value.terminateDialogVisible)
        assertFalse(viewModel.uiState.value.terminating)
        assertEquals(TenantStatus.TERMINATED, viewModel.uiState.value.detail?.status)
        assertTrue(viewModel.uiState.value.terminated)
        viewModel.consumeTerminated()
        assertFalse(viewModel.uiState.value.terminated)

        val result = viewModel.uiState.value.terminationResult
        assertTrue(result != null)
        assertEquals(BigDecimal("500000.00"), result?.settlement?.finalRentBalance)
        assertEquals(BigDecimal("0.00"), result?.settlement?.depositNet)
        assertEquals(BigDecimal("500000.00"), result?.settlement?.netSettlement)
        assertEquals(listOf(5), result?.releasedProperties?.map { it.propertyId })

        viewModel.consumeTerminationResult()
        assertNull(viewModel.uiState.value.terminationResult)
    }

    @Test
    fun `colaborador sin tenant_write no puede abrir dialogo de terminacion`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        val viewModel = viewModel(repository, state = SessionState.LoggedIn(collaboratorUser()))

        viewModel.openDetail("t1")
        viewModel.openTerminateDialog()
        assertFalse(viewModel.uiState.value.terminateDialogVisible)
        assertTrue(repository.terminated.isEmpty())
    }

    @Test
    fun `delete-check bloqueado muestra conteos e impide confirmar`() = runTest {
        val tenant = sampleTenant(localId = "t1", serverId = 21)
        val repository = FakeTenantRepository(listOf(tenant))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "tenant",
                id = 21,
                name = tenant.name,
                blocked = true,
                reason = "El inquilino tiene depósitos o pagos registrados.",
                counts = mapOf(
                    "rents" to 3,
                    "rent_payments" to 2,
                    "deposit_entries" to 1,
                    "documents" to 4,
                    "contacts" to 1,
                    "property_assignments" to 1,
                ),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openDetail("t1")
        viewModel.requestDelete("t1")

        val state = viewModel.uiState.value
        assertEquals(listOf(21), repository.deleteCheckCalls)
        assertTrue(state.deleteCheckVisible)
        assertFalse(state.deleteCheckLoading)
        assertTrue(state.deleteCheck?.blocked == true)
        assertEquals(3, state.deleteCheck?.counts?.get("rents"))
        assertEquals(2, state.deleteCheck?.counts?.get("rent_payments"))
        assertEquals(1, state.deleteCheck?.counts?.get("deposit_entries"))

        viewModel.confirmDelete()

        assertTrue(repository.deleted.isEmpty())
        assertTrue(viewModel.uiState.value.deleteCheckVisible)
    }

    @Test
    fun `delete-check permitido confirma y elimina el inquilino`() = runTest {
        val tenant = sampleTenant(localId = "t1", serverId = 21)
        val repository = FakeTenantRepository(listOf(tenant))
        repository.deleteCheckResult = Result.success(
            DeleteCheck(
                resource = "tenant",
                id = 21,
                name = tenant.name,
                blocked = false,
                counts = mapOf("rents" to 0, "rent_payments" to 0, "deposit_entries" to 0),
            ),
        )
        val viewModel = viewModel(repository)

        viewModel.openDetail("t1")
        viewModel.requestDelete("t1")
        viewModel.confirmDelete()

        assertEquals(listOf("t1"), repository.deleted)
        assertFalse(viewModel.uiState.value.deleteCheckVisible)
        assertTrue(viewModel.uiState.value.deleted)
    }

    @Test
    fun `delete-check offline informa el error y no bloquea el borrado local`() = runTest {
        val tenant = sampleTenant(localId = "t1", serverId = 21)
        val repository = FakeTenantRepository(listOf(tenant))
        repository.deleteCheckResult = Result.failure(ApiFailure.Network(IOException("sin red")))
        val viewModel = viewModel(repository)

        viewModel.openDetail("t1")
        viewModel.requestDelete("t1")

        val state = viewModel.uiState.value
        assertTrue(state.deleteCheckVisible)
        assertNull(state.deleteCheck)
        assertTrue(state.deleteCheckError is ApiFailure.Network)

        viewModel.confirmDelete()

        assertEquals(listOf("t1"), repository.deleted)
    }

    @Test
    fun `aviso de duplicado en alta de inquilino pide confirmacion y luego guarda`() = runTest {
        val repository = FakeTenantRepository(listOf(sampleTenant(localId = "t1", serverId = 21)))
        repository.duplicateWarningResult = DuplicateWarning(
            fields = listOf("name"),
            matches = listOf(DuplicateMatch(id = 21, name = "Inquilino Centro", taxId = null)),
            message = "Ya existe un inquilino activo con el mismo nombre: Inquilino Centro.",
        )
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(validForm())
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        assertFalse(viewModel.uiState.value.saving)
        assertTrue(viewModel.uiState.value.formVisible)
        assertEquals(
            repository.duplicateWarningResult,
            viewModel.uiState.value.duplicateWarning,
        )

        viewModel.submit()

        assertEquals(1, repository.created.size)
        assertNull(viewModel.uiState.value.duplicateWarning)
        assertFalse(viewModel.uiState.value.formVisible)
        assertTrue(viewModel.uiState.value.saved)
    }

    @Test
    fun openCreateForm_initializesPrimaryContactRow() {
        val viewModel = viewModel(FakeTenantRepository())

        viewModel.openCreateForm()

        val state = viewModel.uiState.value
        assertTrue(state.formVisible)
        assertNull(state.editingLocalId)
        assertEquals(listOf(TenantContactForm()), state.form.contacts)
    }

    @Test
    fun submit_allowsEmptyPrefilledPrimaryContactRow() = runTest {
        val repository = FakeTenantRepository()
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(validForm().copy(contacts = listOf(TenantContactForm())))
        viewModel.submit()

        assertEquals(1, repository.created.size)
        assertTrue(repository.created.first().contacts.isEmpty())
        assertFalse(viewModel.uiState.value.contactsError)
        assertTrue(viewModel.uiState.value.saved)
    }

    @Test
    fun submit_rejectsContactRowWithDetailsButBlankName() = runTest {
        val repository = FakeTenantRepository()
        val viewModel = viewModel(repository)

        viewModel.openCreateForm()
        viewModel.onFormChange(
            validForm().copy(
                contacts = listOf(
                    TenantContactForm(),
                    TenantContactForm(name = "   ", email = "contacto@example.com"),
                ),
            ),
        )
        viewModel.submit()

        assertTrue(repository.created.isEmpty())
        assertTrue(viewModel.uiState.value.contactsError)
        assertEquals(setOf(1), viewModel.uiState.value.form.contactNameErrorIndices())
    }

    @Test
    fun onBuildingFilterChange_filtersTenantsByAssignedPropertyBuildingAndClearResets() {
        val buildingA = sampleProperty(
            localId = "b-1",
            serverId = 1,
            name = "Torre A",
            type = PropertyKind.BUILDING,
        )
        val buildingB = sampleProperty(
            localId = "b-2",
            serverId = 2,
            name = "Torre B",
            type = PropertyKind.BUILDING,
        )
        val unitA = sampleProperty(
            localId = "u-10",
            serverId = 10,
            name = "1A",
            type = PropertyKind.APARTMENT,
        ).copy(parentId = 1, floor = "1")
        val unitB = sampleProperty(
            localId = "u-20",
            serverId = 20,
            name = "2B",
            type = PropertyKind.APARTMENT,
        ).copy(parentId = 2, floor = "2")
        val tenantA = sampleTenant(localId = "t-1", serverId = 101, name = "Ana")
            .copy(properties = listOf(TenantProperty(propertyId = 10, rent = "1000")))
        val tenantB = sampleTenant(localId = "t-2", serverId = 102, name = "Beto")
            .copy(properties = listOf(TenantProperty(propertyId = 20, rent = "1200")))
        val tenantNone = sampleTenant(localId = "t-3", serverId = 103, name = "Cora")
            .copy(properties = emptyList())

        val viewModel = viewModel(
            repository = FakeTenantRepository(listOf(tenantA, tenantB, tenantNone)),
            propertyRepository = FakePropertyRepository(listOf(buildingA, buildingB, unitA, unitB)),
        )

        assertEquals(listOf(buildingA, buildingB), viewModel.uiState.value.buildings)
        assertEquals(3, viewModel.uiState.value.tenants.size)
        assertFalse(viewModel.uiState.value.hasActiveFilters)

        viewModel.onBuildingFilterChange(1)

        assertEquals(1, viewModel.uiState.value.buildingFilterId)
        assertTrue(viewModel.uiState.value.hasActiveFilters)
        assertEquals(listOf("t-1"), viewModel.uiState.value.tenants.map { it.localId })

        viewModel.onBuildingFilterChange(2)
        assertEquals(listOf("t-2"), viewModel.uiState.value.tenants.map { it.localId })

        viewModel.clearFilters()

        assertNull(viewModel.uiState.value.buildingFilterId)
        assertFalse(viewModel.uiState.value.hasActiveFilters)
        assertEquals(3, viewModel.uiState.value.tenants.size)
    }
}
