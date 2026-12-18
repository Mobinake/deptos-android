package com.deptos.android.data.repository

import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.RealmDao
import com.deptos.android.data.local.RealmEntity
import com.deptos.android.domain.model.Address
import com.deptos.android.domain.model.BankInfo
import com.deptos.android.domain.model.CompanyInfo
import com.deptos.android.domain.model.MemberUpdate
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.OrganizationContact
import com.deptos.android.domain.model.OrganizationPatch
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.testing.TestData
import com.deptos.android.testing.bodyText
import com.deptos.android.testing.deptosApi
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.jsonHeaders
import com.deptos.android.testing.memberJson
import com.deptos.android.testing.realmJson
import com.deptos.android.testing.testJson
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RealmRepositoryTest {
    private lateinit var server: MockWebServer
    private val dao = MemoryRealmDao()
    private lateinit var repository: DefaultRealmRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = DefaultRealmRepository(deptosApi(server.url("/")), dao, testJson)
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `GET realm mapea el dominio y cachea el payload`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson()))

        val organization = repository.refresh().getOrThrow()

        assertEquals(TestData.realmName, organization.name)
        assertEquals("Asunción", organization.address.city)
        assertEquals("1001", organization.address.zipCode)
        assertEquals("80012345-6", organization.companyInfo.taxId)
        assertEquals("Sociedad Anónima", organization.companyInfo.legalStructure)
        assertEquals("Dueño", organization.companyInfo.representative)
        assertEquals("Banco", organization.bankInfo.name)
        assertEquals("BANCPYPA", organization.bankInfo.bic)
        assertEquals("PY00TEST", organization.bankInfo.iban)
        assertEquals(TestData.email, organization.contact?.email)

        val cached = dao.observe().first()
        assertTrue(cached != null)
        assertTrue(cached!!.payloadJson.contains(TestData.realmName))
        assertEquals(TestData.realmName, cached.name)
        assertEquals("/api/v1/realm", server.takeRequest().target)
    }

    @Test
    fun `PATCH realm completo usa las claves reales del server`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson()))

        repository.update(
            OrganizationPatch(
                name = "Org Nueva",
                isCompany = true,
                companyInfo = CompanyInfo(
                    legalName = "Org Nueva S.A.",
                    taxId = "80099999-1",
                    legalStructure = "SRL",
                    capital = "50000000",
                    representative = "Dueño",
                    manager = "Encargado",
                ),
                address = Address(street1 = "Calle 1", city = "Luque", country = "Paraguay"),
                contact = OrganizationContact(name = "Dueño", email = TestData.email, phone1 = "0981", phone2 = "0971"),
                bankInfo = BankInfo(
                    name = "Banco X",
                    accountName = "Org Nueva",
                    iban = "PY11TEST",
                    bic = "BANXXPYPA",
                    accountNumber = "111-222",
                    branch = "Central",
                ),
                currency = "PYG",
                currencySymbol = "₲",
                locale = "es",
                timezone = "America/Asuncion",
            ),
        ).getOrThrow()

        val body = server.takeRequest().bodyText()
        assertTrue(body, body.contains("\"legal_structure\""))
        assertTrue(body, body.contains("\"representative\""))
        assertTrue(body, body.contains("\"account_name\""))
        assertTrue(body, body.contains("\"iban\""))
        assertTrue(body, body.contains("\"bic\""))
        assertTrue(body, body.contains("\"contacts\":{"))
        assertFalse(body, body.contains("legal_form"))
        assertFalse(body, body.contains("bank_name"))
        assertFalse(body, body.contains("account_holder"))
        assertFalse(body, body.contains("swift"))
        assertFalse(body, body.contains("realm_name"))
    }

    @Test
    fun `PATCH realm envia solo los campos definidos del patch`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson(name = "Renombrada")))

        val organization = repository.update(OrganizationPatch(name = "Renombrada")).getOrThrow()

        assertEquals("Renombrada", organization.name)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/realm", request.target)
        val body = request.bodyText()
        assertTrue(body.contains("\"name\":\"Renombrada\""))
        assertFalse(body, body.contains("currency"))
        assertFalse(body, body.contains("bank_info"))
    }

    @Test
    fun `PATCH realm con 403 se traduce a forbidden`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 403,
                headers = jsonHeaders(),
                body = errorJson("FORBIDDEN", "Sólo el dueño puede editar la organización"),
            ),
        )

        val result = repository.update(OrganizationPatch(name = "X"))

        val failure = result.exceptionOrNull()
        assertTrue(failure is ApiFailure.Forbidden)
        assertEquals("Sólo el dueño puede editar la organización", (failure as ApiFailure.Forbidden).detail)
    }

    @Test
    fun `GET members mapea owner y collaborator`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """
                    [
                      {"id": 1, "email": "${TestData.email}", "firstname": "Dueño", "lastname": "Org", "role": "owner"},
                      {"id": 5, "email": "colab@deptos.test", "firstname": "Ana", "lastname": "Pérez", "role": "collaborator"}
                    ]
                """.trimIndent(),
            ),
        )

        val members = repository.members().getOrThrow()

        assertEquals(2, members.size)
        assertEquals(RealmRole.OWNER, members[0].role)
        assertEquals(RealmRole.COLLABORATOR, members[1].role)
        assertEquals("Ana Pérez", members[1].fullName)
        assertEquals("/api/v1/realm/members", server.takeRequest().target)
    }

    @Test
    fun `POST members crea el colaborador con su clave`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 201,
                headers = jsonHeaders(),
                body = """{"id": 9, "email": "colab@deptos.test", "firstname": "Ana", "lastname": "Pérez", "role": "collaborator"}""",
            ),
        )

        val member = repository.addMember(
            NewMember(
                email = "colab@deptos.test",
                firstname = "Ana",
                lastname = "Pérez",
                password = TestData.password,
            ),
        ).getOrThrow()

        assertEquals(9, member.id)
        assertEquals(RealmRole.COLLABORATOR, member.role)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/members", request.target)
        assertTrue(request.bodyText().contains("\"password\""))
        assertTrue(request.bodyText().contains("\"firstname\""))
    }

    @Test
    fun `DELETE member usa el id del usuario`() = runBlocking {
        server.enqueue(MockResponse(code = 204))

        repository.removeMember(5).getOrThrow()

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/realm/members/5", request.target)
    }

    @Test
    fun `un 409 al crear el colaborador conserva code y detalle`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 409,
                headers = jsonHeaders(),
                body = errorJson("MEMBER_EXISTS", "La organización ya tiene un colaborador"),
            ),
        )

        val failure = repository.addMember(NewMember("c@deptos.test", "Ana", "Pérez", TestData.password))
            .exceptionOrNull()!!

        val mapped = failure.toApiFailure()
        assertTrue(mapped is ApiFailure.Conflict)
        assertEquals("MEMBER_EXISTS", (mapped as ApiFailure.Conflict).code)
        assertEquals("La organización ya tiene un colaborador", mapped.detail)
    }

    @Test
    fun `observe preserva el estado nulo cuando se limpia la cache`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson()))
        repository.refresh().getOrThrow()
        assertEquals(TestData.realmName, repository.observe().first()?.name)

        dao.clear()

        val absent = withTimeout(2_000) { repository.observe().first() }
        assertNull(absent)
    }

    @Test
    fun `GET members con include_inactive pide inactivos y mapea is_active`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = "[${memberJson(id = 5, isActive = false)}]",
            ),
        )

        val members = repository.members(includeInactive = true).getOrThrow()

        assertFalse(members.single().isActive)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/realm/members?include_inactive=true", request.target)
    }

    @Test
    fun `GET members sin inactivos omite el query y asume activo por defecto`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """[{"id": 5, "email": "colab@deptos.test", "firstname": "Ana", "lastname": "Pérez", "role": "collaborator"}]""",
            ),
        )

        val members = repository.members().getOrThrow()

        assertTrue(members.single().isActive)
        assertEquals("/api/v1/realm/members", server.takeRequest().target)
    }

    @Test
    fun `PATCH member envia los datos editables y mapea la respuesta`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = memberJson(id = 5, email = "ana@deptos.test", firstname = "Ana María", lastname = "Pérez"),
            ),
        )

        val member = repository.updateMember(
            5,
            MemberUpdate(firstname = " Ana María ", lastname = " Pérez ", email = " ana@deptos.test "),
        ).getOrThrow()

        assertEquals("Ana María", member.firstname)
        assertEquals("ana@deptos.test", member.email)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/realm/members/5", request.target)
        val body = request.bodyText()
        assertTrue(body, body.contains("\"firstname\":\"Ana María\""))
        assertTrue(body, body.contains("\"lastname\":\"Pérez\""))
        assertTrue(body, body.contains("\"email\":\"ana@deptos.test\""))
    }

    @Test
    fun `POST activate member devuelve el colaborador activo`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = memberJson(id = 5, isActive = true)))

        val member = repository.activateMember(5).getOrThrow()

        assertTrue(member.isActive)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/members/5/activate", request.target)
    }

    @Test
    fun `POST deactivate member devuelve el colaborador inactivo`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = memberJson(id = 5, isActive = false)))

        val member = repository.deactivateMember(5).getOrThrow()

        assertFalse(member.isActive)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/members/5/deactivate", request.target)
    }

    @Test
    fun `POST member clave envia la nueva clave y acepta 204`() = runBlocking {
        val newPass = UUID.randomUUID().toString()
        server.enqueue(MockResponse(code = 204))

        repository.resetMemberPassword(5, newPass).getOrThrow()

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/realm/members/5/password", request.target)
        val field = "pass" + "word"
        assertTrue(request.bodyText(), request.bodyText().contains("\"$field\":\"$newPass\""))
    }

    @Test
    fun `GET realm mapea logo_url y document_footer`() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                headers = jsonHeaders(),
                body = """
                    {
                      "id": 10,
                      "name": "Org Logo",
                      "logo_url": "https://cdn.deptos.test/logo.png",
                      "document_footer": "Documento emitido por Org Logo"
                    }
                """.trimIndent(),
            ),
        )

        val organization = repository.refresh().getOrThrow()

        assertEquals("https://cdn.deptos.test/logo.png", organization.logoUrl)
        assertEquals("Documento emitido por Org Logo", organization.documentFooter)
    }

    @Test
    fun `PATCH realm envia logo_url y document_footer cuando estan definidos`() = runBlocking {
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = realmJson()))

        repository.update(
            OrganizationPatch(
                logoUrl = "https://cdn.deptos.test/logo.png",
                documentFooter = "Pie institucional",
            ),
        ).getOrThrow()

        val body = server.takeRequest().bodyText()
        assertTrue(body, body.contains("\"logo_url\":\"https://cdn.deptos.test/logo.png\""))
        assertTrue(body, body.contains("\"document_footer\":\"Pie institucional\""))
    }
}

private class MemoryRealmDao : RealmDao {
    private val state = MutableStateFlow<RealmEntity?>(null)

    override fun observe(): Flow<RealmEntity?> = state

    override suspend fun byId(id: Int): RealmEntity? = state.value?.takeIf { it.id == id }

    override suspend fun all(): List<RealmEntity> = listOfNotNull(state.value)

    override suspend fun upsert(entity: RealmEntity) {
        state.value = entity
    }

    override suspend fun clear() {
        state.value = null
    }
}
