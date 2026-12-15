package com.deptos.android.testing

import com.deptos.android.core.datastore.OnboardingStorage
import com.deptos.android.core.datastore.ServerUrlStorage
import com.deptos.android.core.security.CryptoManager
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.SignupRequest
import com.deptos.android.core.session.StoredSession
import com.deptos.android.domain.model.Address
import com.deptos.android.domain.model.BankInfo
import com.deptos.android.domain.model.CompanyInfo
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationContact
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.OrganizationPatch
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.repository.RealmRepository
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException

/** Datos de prueba generados: nunca credenciales literales. */
object TestData {
    val email: String = "user-" + UUID.randomUUID().toString().take(8) + "@deptos.test"
    val password: String = UUID.randomUUID().toString()
    val newPassword: String = UUID.randomUUID().toString()
    val accessToken: String = "access-" + UUID.randomUUID()
    val refreshToken: String = "refresh-" + UUID.randomUUID()
    val realmName: String = "Org " + UUID.randomUUID().toString().take(6)
}

fun jsonHeaders(): Headers = Headers.headersOf("Content-Type", "application/json")

fun httpError(
    code: Int,
    body: String = "{}",
    url: String = "https://deptos.local/api/v1/recurso",
    headers: Map<String, String> = emptyMap(),
): HttpException {
    val raw = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("error")
        .apply { headers.forEach { (name, value) -> header(name, value) } }
        .build()
    return HttpException(retrofit2.Response.error<Any>(body.toResponseBody("application/json".toMediaType()), raw))
}

object IdentityCrypto : CryptoManager {
    override fun encrypt(plainText: String): String = "v1:" + plainText

    override fun decrypt(payload: String): String? = payload.removePrefix("v1:")
}

class MemorySessionStorage : SessionStorage, SessionCleaner {
    var stored: StoredSession? = null
    var clearCalls = 0

    override suspend fun read(): StoredSession? = stored

    override suspend fun write(session: StoredSession) {
        stored = session
    }

    override suspend fun updateTokens(accessToken: String, refreshToken: String) {
        stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
    }

    override suspend fun clearStored() {
        stored = null
        clearCalls += 1
    }
}

class MemoryServerUrlStorage : ServerUrlStorage {
    var stored: String? = null
    var clearCalls = 0

    override suspend fun read(): String? = stored

    override suspend fun write(url: String) {
        stored = url
    }

    override suspend fun clear() {
        stored = null
        clearCalls += 1
    }
}

class MemoryOnboardingStorage(initialRealm: Int? = null) : OnboardingStorage {
    private val state = MutableStateFlow(initialRealm)

    override val completedRealmId: Flow<Int?> = state

    override suspend fun markCompleted(realmId: Int) {
        state.value = realmId
    }

    override suspend fun clear() {
        state.value = null
    }
}

class FakeSessionLocalStore : SessionLocalStore {
    var cached: UserAccount? = null
    var clearCalls = 0

    override suspend fun cacheUser(user: UserAccount) {
        cached = user
    }

    override suspend fun clearLocalData() {
        cached = null
        clearCalls += 1
    }
}

fun ownerUser(
    id: Int = 1,
    realmId: Int = 10,
    permissions: Set<String> = emptySet(),
): UserAccount = UserAccount(
    id = id,
    email = TestData.email,
    firstname = "Dueño",
    lastname = "Org",
    realmId = realmId,
    role = RealmRole.OWNER,
    permissions = permissions,
)

fun collaboratorUser(id: Int = 2, realmId: Int = 10): UserAccount = UserAccount(
    id = id,
    email = "collab-" + UUID.randomUUID().toString().take(8) + "@deptos.test",
    firstname = "Colaborador",
    lastname = "Org",
    realmId = realmId,
    role = RealmRole.COLLABORATOR,
    permissions = setOf(Permissions.REALM_VIEW, Permissions.PROPERTY_VIEW, Permissions.LEASE_VIEW),
)

class FakeAuthGateway(
    initialState: SessionState = SessionState.LoggedOut,
    var loginResult: Result<Unit> = Result.success(Unit),
    var signupResult: Result<Unit> = Result.success(Unit),
    var signupOpenResult: Result<Boolean> = Result.success(true),
    var changePasswordResult: Result<Unit> = Result.success(Unit),
    var refreshProfileResult: Result<Unit> = Result.success(Unit),
    var overrideServerUrlResult: Boolean = true,
) : AuthGateway {
    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    var lastLogin: Pair<String, String>? = null
    var lastSignup: SignupRequest? = null
    var lastPasswordChange: Pair<String, String>? = null
    var lastServerUrl: String? = null

    override suspend fun bootstrap() = Unit

    override suspend fun login(email: String, password: String): Result<Unit> {
        lastLogin = email to password
        return loginResult
    }

    override suspend fun signup(request: SignupRequest): Result<Unit> {
        lastSignup = request
        return signupResult
    }

    override suspend fun signupOpen(): Result<Boolean> = signupOpenResult

    override suspend fun logout() {
        _state.value = SessionState.LoggedOut
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        lastPasswordChange = currentPassword to newPassword
        return changePasswordResult
    }

    override suspend fun refreshProfile(): Result<Unit> = refreshProfileResult

    override suspend fun overrideServerUrl(url: String): Boolean {
        lastServerUrl = url
        return overrideServerUrlResult
    }
}

fun sampleOrganization(
    id: Int = 10,
    name: String = TestData.realmName,
    city: String = "Asunción",
): Organization = Organization(
    id = id,
    name = name,
    isCompany = true,
    companyInfo = CompanyInfo(
        legalName = name + " S.A.",
        taxId = "80012345-6",
        legalStructure = "Sociedad Anónima",
        capital = "100000000",
        representative = "Dueño",
        manager = "Encargado",
    ),
    address = Address(street1 = "Av. Siempreviva 742", city = city, country = "Paraguay"),
    contact = OrganizationContact(name = "Dueño", email = TestData.email, phone1 = "0981"),
    bankInfo = BankInfo(
        name = "Banco",
        accountName = name,
        iban = "PY00TEST",
        bic = "BANCPYPA",
        accountNumber = "000-111",
        branch = "Central",
    ),
    currency = "PYG",
    currencySymbol = "₲",
    locale = "es",
    timezone = "America/Asuncion",
)

class FakeRealmRepository(
    var organization: Organization = sampleOrganization(),
    var updateResult: Result<Organization>? = null,
    var membersResult: Result<List<OrganizationMember>> = Result.success(emptyList()),
    var addMemberResult: Result<OrganizationMember>? = null,
    var removeMemberResult: Result<Unit> = Result.success(Unit),
) : RealmRepository {
    private val flow = MutableStateFlow<Organization?>(organization)
    var refreshCalls = 0
    var updatePatches = mutableListOf<OrganizationPatch>()
    var addedMembers = mutableListOf<NewMember>()
    var removedIds = mutableListOf<Int>()

    override fun observe(): Flow<Organization?> = flow

    override suspend fun refresh(): Result<Organization> {
        refreshCalls += 1
        flow.value = organization
        return Result.success(organization)
    }

    override suspend fun update(patch: OrganizationPatch): Result<Organization> {
        updatePatches += patch
        val result = updateResult ?: Result.success(organization)
        result.getOrNull()?.let { flow.value = it }
        return result
    }

    override suspend fun members(): Result<List<OrganizationMember>> = membersResult

    override suspend fun addMember(member: NewMember): Result<OrganizationMember> {
        addedMembers += member
        return addMemberResult ?: Result.success(
            OrganizationMember(id = 99, email = member.email, firstname = member.firstname, lastname = member.lastname),
        )
    }

    override suspend fun removeMember(userId: Int): Result<Unit> {
        removedIds += userId
        return removeMemberResult
    }
}
