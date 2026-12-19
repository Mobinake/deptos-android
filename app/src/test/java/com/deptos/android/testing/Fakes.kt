package com.deptos.android.testing

import com.deptos.android.core.datastore.OnboardingStorage
import com.deptos.android.core.datastore.RenewalBaseline
import com.deptos.android.core.datastore.RenewalRecord
import com.deptos.android.core.datastore.RentFilterStorage
import com.deptos.android.core.datastore.RentPeriodFilter
import com.deptos.android.core.datastore.ServerUrlStorage
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LanguageStorage
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.security.CryptoManager
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionState
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.SignupRequest
import com.deptos.android.core.session.StoredSession
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.data.remote.dto.TemplateDto
import com.deptos.android.domain.model.ActivityMonth
import com.deptos.android.domain.model.Document
import com.deptos.android.domain.model.DocumentDraft
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailSendRequest
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning
import com.deptos.android.domain.model.Template
import com.deptos.android.domain.model.TemplateDraft
import com.deptos.android.domain.model.TemplateKind
import com.deptos.android.domain.model.ActivityTenant
import com.deptos.android.domain.model.Address
import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.domain.model.BankInfo
import com.deptos.android.domain.model.CompanyInfo
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.model.DashboardMonth
import com.deptos.android.domain.model.DashboardPeriod
import com.deptos.android.domain.model.DashboardProperties
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.MemberUpdate
import com.deptos.android.domain.model.NewMember
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationContact
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.OrganizationPatch
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.ReleasedProperty
import com.deptos.android.domain.model.RentAdjustmentDraft
import com.deptos.android.domain.model.RentAdjustmentsDraft
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineKind
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.model.RentTotal
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TopDebtor
import com.deptos.android.domain.model.TenantContact
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantProperty
import com.deptos.android.domain.model.TenantPropertyDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.domain.model.TerminationSettlement
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.repository.DashboardRepository
import com.deptos.android.domain.repository.DocumentRepository
import com.deptos.android.domain.repository.EmailRepository
import com.deptos.android.domain.repository.ExportRepository
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PdfRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.RentRepository
import com.deptos.android.domain.repository.SearchRepository
import com.deptos.android.domain.repository.TemplateRepository
import com.deptos.android.domain.repository.TenantRepository
import android.net.Uri
import java.io.File
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import com.deptos.android.domain.model.ReminderThresholds
import com.deptos.android.domain.model.WhatsappReminders
import com.deptos.android.domain.repository.ReminderRepository
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.domain.model.ReceiptSeriesDraft
import com.deptos.android.domain.repository.PaymentMethodRepository
import com.deptos.android.domain.repository.ReceiptSeriesRepository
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

fun renewHeaders(replayed: Boolean): Headers = Headers.headersOf(
    "Content-Type",
    "application/json",
    "Idempotent-Replayed",
    replayed.toString(),
)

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
    var signOutPending: Long? = null
    var localDataCleanupPending = false

    override suspend fun read(): StoredSession? = stored

    override suspend fun write(session: StoredSession) {
        stored = session
        signOutPending = null
    }

    override suspend fun updateTokens(accessToken: String, refreshToken: String) {
        stored = stored?.copy(accessToken = accessToken, refreshToken = refreshToken)
    }

    override suspend fun clearStored() {
        stored = null
        signOutPending = null
        clearCalls += 1
    }

    override suspend fun markSignOutPending(sessionId: Long) {
        signOutPending = sessionId
    }

    override suspend fun pendingSignOutSessionId(): Long? = signOutPending

    override suspend fun clearSignOutPending() {
        signOutPending = null
    }

    override suspend fun markLocalDataCleanupPending() {
        localDataCleanupPending = true
    }

    override suspend fun isLocalDataCleanupPending(): Boolean = localDataCleanupPending

    override suspend fun clearLocalDataCleanupPending() {
        localDataCleanupPending = false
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

class MemoryLanguageStorage(initial: AppLanguage = AppLanguage.default) : LanguageStorage {
    private val state = MutableStateFlow(initial)

    override val language: Flow<AppLanguage> = state

    override suspend fun read(): AppLanguage = state.value

    override suspend fun write(language: AppLanguage) {
        state.value = language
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
    permissions = setOf(
        Permissions.REALM_VIEW,
        Permissions.PROPERTY_VIEW,
        Permissions.LEASE_VIEW,
        Permissions.TENANT_VIEW,
        Permissions.RENT_VIEW,
        Permissions.DASHBOARD_VIEW,
    ),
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

    fun setState(state: SessionState) {
        _state.value = state
    }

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

fun freshOrganization(
    id: Int = 10,
    name: String = TestData.realmName,
): Organization = Organization(id = id, name = name)

class FakeRealmRepository(
    var organization: Organization = sampleOrganization(),
    var refreshResult: Result<Organization>? = null,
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
    var updateMemberResult: Result<OrganizationMember>? = null
    var activateMemberResult: Result<OrganizationMember>? = null
    var deactivateMemberResult: Result<OrganizationMember>? = null
    var resetMemberPassResult: Result<Unit> = Result.success(Unit)
    val membersIncludeInactiveCalls = mutableListOf<Boolean>()
    val updatedMembers = mutableListOf<Pair<Int, MemberUpdate>>()
    val activatedIds = mutableListOf<Int>()
    val deactivatedIds = mutableListOf<Int>()
    val resetPassCalls = mutableListOf<Pair<Int, String>>()

    override fun observe(): Flow<Organization?> = flow

    override suspend fun refresh(): Result<Organization> {
        refreshCalls += 1
        val configuredResult = refreshResult
        if (configuredResult != null) {
            configuredResult.getOrNull()?.let { flow.value = it }
            return configuredResult
        }
        flow.value = organization
        return Result.success(organization)
    }

    override suspend fun update(patch: OrganizationPatch): Result<Organization> {
        updatePatches += patch
        val result = updateResult ?: Result.success(organization)
        result.getOrNull()?.let { flow.value = it }
        return result
    }

    override suspend fun members(includeInactive: Boolean): Result<List<OrganizationMember>> {
        membersIncludeInactiveCalls += includeInactive
        val result = membersResult
        return if (includeInactive) result else result.map { list -> list.filter { it.isActive } }
    }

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

    override suspend fun updateMember(userId: Int, update: MemberUpdate): Result<OrganizationMember> {
        updatedMembers += userId to update
        return updateMemberResult ?: Result.success(
            OrganizationMember(
                id = userId,
                email = update.email.orEmpty(),
                firstname = update.firstname.orEmpty(),
                lastname = update.lastname.orEmpty(),
                role = RealmRole.COLLABORATOR,
            ),
        )
    }

    override suspend fun activateMember(userId: Int): Result<OrganizationMember> {
        activatedIds += userId
        return activateMemberResult ?: Result.success(
            OrganizationMember(id = userId, email = TestData.email, role = RealmRole.COLLABORATOR, isActive = true),
        )
    }

    override suspend fun deactivateMember(userId: Int): Result<OrganizationMember> {
        deactivatedIds += userId
        return deactivateMemberResult ?: Result.success(
            OrganizationMember(id = userId, email = TestData.email, role = RealmRole.COLLABORATOR, isActive = false),
        )
    }

    override suspend fun resetMemberPassword(userId: Int, newPass: String): Result<Unit> {
        resetPassCalls += userId to newPass
        return resetMemberPassResult
    }
}

class RecordingSyncTrigger : SyncTrigger {
    var calls = 0

    override fun requestSync() {
        calls += 1
    }
}

class MemorySyncStateStorage : SyncStateStorage {
    private var generationValue = 0L
    private val values = mutableMapOf<SyncEntityType, String>()
    private val sessions = mutableMapOf<SyncEntityType, Long>()
    private val epochs = mutableMapOf<SyncEntityType, Long>()
    private val renewalRecords = mutableMapOf<String, RenewalRecord>()
    var renewalSaveCalls = 0

    override suspend fun generation(): Long = generationValue

    override suspend fun lastSyncAt(entityType: SyncEntityType): String? {
        val storedSession = sessions[entityType]
        if (storedSession != null && storedSession != generationValue) return null
        return values[entityType]
    }

    override suspend fun setLastSyncAt(entityType: SyncEntityType, value: String, expectedSession: Long) {
        if (expectedSession != generationValue) return
        val storedSession = sessions[entityType]
        if (storedSession != null && storedSession != expectedSession) return
        values[entityType] = value
        sessions[entityType] = expectedSession
    }

    override suspend fun onlineEpoch(entityType: SyncEntityType): Long = epochs[entityType] ?: 0L

    override suspend fun bumpOnlineEpoch(entityType: SyncEntityType) {
        epochs[entityType] = (epochs[entityType] ?: 0L) + 1L
    }

    override suspend fun renewalRecord(tenantLocalId: String): RenewalRecord? =
        renewalRecords[tenantLocalId]

    override suspend fun saveRenewalRecord(tenantLocalId: String, record: RenewalRecord) {
        renewalSaveCalls += 1
        renewalRecords[tenantLocalId] = record
    }

    override suspend fun renewalKey(tenantLocalId: String): String? =
        renewalRecords[tenantLocalId]?.key

    override suspend fun renewalBaseline(tenantLocalId: String): RenewalBaseline? =
        renewalRecords[tenantLocalId]?.baseline

    override suspend fun clearRenewalKey(tenantLocalId: String) {
        renewalRecords.remove(tenantLocalId)
    }

    override suspend fun resetForSession(): Long {
        generationValue += 1
        values.clear()
        sessions.clear()
        renewalRecords.clear()
        return generationValue
    }

    override suspend fun clear(entityType: SyncEntityType) {
        values.remove(entityType)
        sessions.remove(entityType)
    }

    override suspend fun clear() {
        values.clear()
        sessions.clear()
        renewalRecords.clear()
    }
}

fun sampleProperty(
    localId: String = "prop-" + UUID.randomUUID().toString().take(8),
    serverId: Int? = null,
    name: String = "Depto " + UUID.randomUUID().toString().take(4),
    type: PropertyKind = PropertyKind.APARTMENT,
    city: String = "Asunción",
    price: String? = "1500000.00",
    surface: String? = "55.50",
    status: String = Property.STATUS_VACANT,
    syncStatus: SyncStatus = SyncStatus.SYNCED,
): Property = Property(
    localId = localId,
    serverId = serverId,
    name = name,
    type = type,
    city = city,
    price = price,
    surface = surface,
    status = status,
    syncStatus = syncStatus,
)

fun sampleLease(
    localId: String = "lease-" + UUID.randomUUID().toString().take(8),
    serverId: Int? = null,
    name: String = "Plantilla " + UUID.randomUUID().toString().take(4),
    numberOfTerms: Int = 12,
    timeRange: LeaseTimeRange = LeaseTimeRange.MONTHS,
    active: Boolean = true,
    autoRenew: Boolean = false,
    syncStatus: SyncStatus = SyncStatus.SYNCED,
): Lease = Lease(
    localId = localId,
    serverId = serverId,
    name = name,
    numberOfTerms = numberOfTerms,
    timeRange = timeRange,
    active = active,
    autoRenew = autoRenew,
    syncStatus = syncStatus,
)

class FakePropertyRepository(initial: List<Property> = emptyList()) : PropertyRepository {
    private val items = MutableStateFlow(initial)
    val created = mutableListOf<PropertyDraft>()
    val updated = mutableListOf<Pair<String, PropertyDraft>>()
    val deleted = mutableListOf<String>()
    val retried = mutableListOf<String>()
    val discarded = mutableListOf<String>()
    var createResult: Result<Property>? = null
    var updateResult: Result<Property>? = null
    var deleteResult: Result<Unit>? = null
    var retryResult: Result<Unit>? = null
    var discardResult: Result<Unit>? = null
    var createGate: CompletableDeferred<Unit>? = null
    var updateGate: CompletableDeferred<Unit>? = null
    var deleteGate: CompletableDeferred<Unit>? = null

    override fun observeProperties(query: String, kind: PropertyKind?): Flow<List<Property>> =
        items.map { list ->
            list.filter { property ->
                val matchesQuery = query.isBlank() ||
                    property.name.contains(query, ignoreCase = true) ||
                    property.description.orEmpty().contains(query, ignoreCase = true) ||
                    property.city.orEmpty().contains(query, ignoreCase = true) ||
                    property.street1.orEmpty().contains(query, ignoreCase = true)
                val matchesKind = kind == null || property.type == kind
                matchesQuery && matchesKind
            }
        }

    override fun observeProperty(localId: String): Flow<Property?> =
        items.map { list -> list.firstOrNull { it.localId == localId } }

    override suspend fun create(draft: PropertyDraft): Result<Property> {
        created += draft
        createGate?.await()
        createResult?.let { return it }
        val entity = Property(
            localId = "prop-" + UUID.randomUUID().toString().take(8),
            name = draft.name,
            type = draft.type,
            description = draft.description,
            surface = draft.surface,
            price = draft.price,
            syncStatus = SyncStatus.PENDING_CREATE,
        )
        items.value = items.value + entity
        return Result.success(entity)
    }

    override suspend fun update(localId: String, draft: PropertyDraft): Result<Property> {
        updated += localId to draft
        updateGate?.await()
        updateResult?.let { return it }
        val existing = items.value.firstOrNull { it.localId == localId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val updatedEntity = existing.copy(
            name = draft.name,
            type = draft.type,
            description = draft.description,
            surface = draft.surface,
            price = draft.price,
            syncStatus = if (existing.syncStatus == SyncStatus.FAILED_CONFLICT) {
                SyncStatus.FAILED_CONFLICT
            } else {
                SyncStatus.PENDING_UPDATE
            },
        )
        items.value = items.value.map { if (it.localId == localId) updatedEntity else it }
        return Result.success(updatedEntity)
    }

    override suspend fun delete(localId: String): Result<Unit> {
        deleted += localId
        deleteGate?.await()
        deleteResult?.let { return it }
        items.value = items.value.filterNot { it.localId == localId }
        return Result.success(Unit)
    }

    override suspend fun retryConflict(localId: String): Result<Unit> {
        retried += localId
        retryResult?.let { return it }
        items.value = items.value.map {
            if (it.localId == localId) {
                it.copy(
                    syncStatus = if (it.serverId == null) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE,
                )
            } else {
                it
            }
        }
        return Result.success(Unit)
    }

    override suspend fun discardLocalChange(localId: String): Result<Unit> {
        discarded += localId
        discardResult?.let { return it }
        items.value = items.value.mapNotNull { property ->
            if (property.localId != localId) {
                property
            } else if (property.serverId == null) {
                null
            } else {
                property.copy(syncStatus = SyncStatus.SYNCED)
            }
        }
        return Result.success(Unit)
    }

    override suspend fun pullDelta(): Result<Unit> = Result.success(Unit)

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun findLocalIdByServerId(serverId: Int): String? =
        items.value.firstOrNull { it.serverId == serverId }?.localId

    val deleteCheckCalls = mutableListOf<Int>()
    var deleteCheckResult: Result<DeleteCheck>? = null
    var duplicateWarningResult: DuplicateWarning? = null

    override suspend fun deleteCheck(serverId: Int): Result<DeleteCheck> {
        deleteCheckCalls += serverId
        return deleteCheckResult ?: Result.success(
            DeleteCheck(resource = "property", id = serverId, name = "", blocked = false),
        )
    }

    override suspend fun duplicateWarning(localId: String?, draft: PropertyDraft): DuplicateWarning? =
        duplicateWarningResult
}

class FakeLeaseRepository(initial: List<Lease> = emptyList()) : LeaseRepository {
    private val items = MutableStateFlow(initial)
    val created = mutableListOf<LeaseDraft>()
    val updated = mutableListOf<Pair<String, LeaseDraft>>()
    val deleted = mutableListOf<String>()
    val retried = mutableListOf<String>()
    val discarded = mutableListOf<String>()
    var createResult: Result<Lease>? = null
    var updateResult: Result<Lease>? = null
    var deleteResult: Result<Unit>? = null
    var retryResult: Result<Unit>? = null
    var discardResult: Result<Unit>? = null
    var createGate: CompletableDeferred<Unit>? = null
    var updateGate: CompletableDeferred<Unit>? = null
    var deleteGate: CompletableDeferred<Unit>? = null

    override fun observeLeases(activeOnly: Boolean?): Flow<List<Lease>> =
        items.map { list -> list.filter { activeOnly == null || it.active == activeOnly } }

    override fun observeLease(localId: String): Flow<Lease?> =
        items.map { list -> list.firstOrNull { it.localId == localId } }

    override suspend fun create(draft: LeaseDraft): Result<Lease> {
        created += draft
        createGate?.await()
        createResult?.let { return it }
        val entity = Lease(
            localId = "lease-" + UUID.randomUUID().toString().take(8),
            name = draft.name,
            description = draft.description,
            numberOfTerms = draft.numberOfTerms,
            timeRange = draft.timeRange,
            active = draft.active,
            autoRenew = draft.autoRenew,
            syncStatus = SyncStatus.PENDING_CREATE,
        )
        items.value = items.value + entity
        return Result.success(entity)
    }

    override suspend fun update(localId: String, draft: LeaseDraft): Result<Lease> {
        updated += localId to draft
        updateGate?.await()
        updateResult?.let { return it }
        val existing = items.value.firstOrNull { it.localId == localId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val updatedEntity = existing.copy(
            name = draft.name,
            description = draft.description,
            numberOfTerms = draft.numberOfTerms,
            timeRange = draft.timeRange,
            active = draft.active,
            autoRenew = draft.autoRenew,
            syncStatus = if (existing.syncStatus == SyncStatus.FAILED_CONFLICT) {
                SyncStatus.FAILED_CONFLICT
            } else {
                SyncStatus.PENDING_UPDATE
            },
        )
        items.value = items.value.map { if (it.localId == localId) updatedEntity else it }
        return Result.success(updatedEntity)
    }

    override suspend fun delete(localId: String): Result<Unit> {
        deleted += localId
        deleteGate?.await()
        deleteResult?.let { return it }
        items.value = items.value.filterNot { it.localId == localId }
        return Result.success(Unit)
    }

    override suspend fun retryConflict(localId: String): Result<Unit> {
        retried += localId
        retryResult?.let { return it }
        items.value = items.value.map {
            if (it.localId == localId) {
                it.copy(
                    syncStatus = if (it.serverId == null) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE,
                )
            } else {
                it
            }
        }
        return Result.success(Unit)
    }

    override suspend fun discardLocalChange(localId: String): Result<Unit> {
        discarded += localId
        discardResult?.let { return it }
        items.value = items.value.mapNotNull { lease ->
            if (lease.localId != localId) {
                lease
            } else if (lease.serverId == null) {
                null
            } else {
                lease.copy(syncStatus = SyncStatus.SYNCED)
            }
        }
        return Result.success(Unit)
    }

    override suspend fun pullDelta(): Result<Unit> = Result.success(Unit)

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun findLocalIdByServerId(serverId: Int): String? =
        items.value.firstOrNull { it.serverId == serverId }?.localId

    val deleteCheckCalls = mutableListOf<Int>()
    var deleteCheckResult: Result<DeleteCheck>? = null
    var duplicateWarningResult: DuplicateWarning? = null

    override suspend fun deleteCheck(serverId: Int): Result<DeleteCheck> {
        deleteCheckCalls += serverId
        return deleteCheckResult ?: Result.success(
            DeleteCheck(resource = "lease", id = serverId, name = "", blocked = false),
        )
    }

    override suspend fun duplicateWarning(localId: String?, draft: LeaseDraft): DuplicateWarning? =
        duplicateWarningResult
}

fun sampleTenant(
    localId: String = "tenant-" + UUID.randomUUID().toString().take(8),
    serverId: Int? = null,
    reference: String? = null,
    leaseId: Int = 3,
    name: String = "Inquilino " + UUID.randomUUID().toString().take(4),
    isCompany: Boolean = false,
    company: String? = null,
    beginDate: String = "2026-01-01",
    endDate: String = "2026-12-31",
    status: TenantStatus = TenantStatus.ACTIVE,
    depositBalance: String = "0.00",
    renewalCount: Int = 0,
    contacts: List<TenantContact> = emptyList(),
    properties: List<TenantProperty> = listOf(
        TenantProperty(propertyId = 5, rent = "1500000.00"),
    ),
    deposits: List<SecurityDeposit> = emptyList(),
    syncStatus: SyncStatus = SyncStatus.SYNCED,
): Tenant = Tenant(
    localId = localId,
    serverId = serverId,
    reference = reference,
    leaseId = leaseId,
    name = name,
    isCompany = isCompany,
    company = company,
    beginDate = beginDate,
    endDate = endDate,
    status = status,
    depositBalance = depositBalance,
    renewalCount = renewalCount,
    contacts = contacts,
    properties = properties,
    deposits = deposits,
    syncStatus = syncStatus,
)

fun sampleTenantDraft(
    name: String = "Inquilino " + UUID.randomUUID().toString().take(4),
    leaseId: Int = 3,
    reference: String? = null,
    beginDate: String = "2026-01-01",
    endDate: String = "2026-12-31",
    contacts: List<TenantContactDraft> = listOf(TenantContactDraft(name = "Contacto Principal")),
    properties: List<TenantPropertyDraft> = listOf(
        TenantPropertyDraft(propertyId = 5, rent = "1500000.00"),
    ),
): TenantDraft = TenantDraft(
    reference = reference,
    leaseId = leaseId,
    name = name,
    beginDate = beginDate,
    endDate = endDate,
    contacts = contacts,
    properties = properties,
)

class FakeTenantRepository(initial: List<Tenant> = emptyList()) : TenantRepository {
    private val items = MutableStateFlow(initial)
    val created = mutableListOf<TenantDraft>()
    val updated = mutableListOf<Pair<String, TenantDraft>>()
    val deleted = mutableListOf<String>()
    val retried = mutableListOf<String>()
    val discarded = mutableListOf<String>()
    val deposits = mutableListOf<Pair<String, SecurityDepositDraft>>()
    val depositKeys = mutableListOf<String?>()
    val renewed = mutableListOf<String>()
    val terminated = mutableListOf<Pair<String, TenantTerminationDraft>>()
    val terminateKeys = mutableListOf<String?>()
    var createResult: Result<Tenant>? = null
    var updateResult: Result<Tenant>? = null
    var deleteResult: Result<Unit>? = null
    var retryResult: Result<Unit>? = null
    var discardResult: Result<Unit>? = null
    var addDepositResult: Result<SecurityDeposit>? = null
    var renewResult: Result<Tenant>? = null
    var terminateResult: Result<TenantTerminationResult>? = null
    var createGate: CompletableDeferred<Unit>? = null
    var updateGate: CompletableDeferred<Unit>? = null
    var deleteGate: CompletableDeferred<Unit>? = null
    var renewGate: CompletableDeferred<Unit>? = null
    var terminateGate: CompletableDeferred<Unit>? = null
    var depositGate: CompletableDeferred<Unit>? = null
    var findGate: CompletableDeferred<Unit>? = null

    override fun observeTenants(query: String, status: TenantStatus?): Flow<List<Tenant>> =
        items.map { list ->
            list.filter { tenant ->
                val matchesQuery = query.isBlank() ||
                    tenant.name.contains(query, ignoreCase = true) ||
                    tenant.reference.orEmpty().contains(query, ignoreCase = true) ||
                    tenant.company.orEmpty().contains(query, ignoreCase = true) ||
                    tenant.city.orEmpty().contains(query, ignoreCase = true)
                val matchesStatus = status == null || tenant.status == status
                matchesQuery && matchesStatus
            }
        }

    override fun observeTenant(localId: String): Flow<Tenant?> =
        items.map { list -> list.firstOrNull { it.localId == localId } }

    override suspend fun create(draft: TenantDraft): Result<Tenant> {
        created += draft
        createGate?.await()
        createResult?.let { return it }
        val entity = Tenant(
            localId = "tenant-" + UUID.randomUUID().toString().take(8),
            reference = draft.reference,
            leaseId = draft.leaseId,
            name = draft.name,
            isCompany = draft.isCompany,
            company = draft.company,
            beginDate = draft.beginDate,
            endDate = draft.endDate,
            isVat = draft.isVat,
            vatRatio = draft.vatRatio,
            discount = draft.discount,
            contacts = draft.contacts.map { TenantContact(name = it.name, email = it.email) },
            properties = draft.properties.map {
                TenantProperty(
                    propertyId = it.propertyId,
                    rent = it.rent,
                    expenses = it.expenses,
                    entryDate = it.entryDate,
                    exitDate = it.exitDate,
                )
            },
            syncStatus = SyncStatus.PENDING_CREATE,
        )
        items.value = items.value + entity
        return Result.success(entity)
    }

    override suspend fun update(localId: String, draft: TenantDraft): Result<Tenant> {
        updated += localId to draft
        updateGate?.await()
        updateResult?.let { return it }
        val existing = items.value.firstOrNull { it.localId == localId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val updatedEntity = existing.copy(
            reference = draft.reference,
            leaseId = draft.leaseId,
            name = draft.name,
            isCompany = draft.isCompany,
            company = draft.company,
            beginDate = draft.beginDate,
            endDate = draft.endDate,
            isVat = draft.isVat,
            vatRatio = draft.vatRatio,
            discount = draft.discount,
            contacts = draft.contacts.map { TenantContact(name = it.name, email = it.email) },
            properties = draft.properties.map {
                TenantProperty(
                    propertyId = it.propertyId,
                    rent = it.rent,
                    expenses = it.expenses,
                    entryDate = it.entryDate,
                    exitDate = it.exitDate,
                )
            },
            syncStatus = if (existing.syncStatus == SyncStatus.FAILED_CONFLICT) {
                SyncStatus.FAILED_CONFLICT
            } else {
                SyncStatus.PENDING_UPDATE
            },
        )
        items.value = items.value.map { if (it.localId == localId) updatedEntity else it }
        return Result.success(updatedEntity)
    }

    override suspend fun delete(localId: String): Result<Unit> {
        deleted += localId
        deleteGate?.await()
        deleteResult?.let { return it }
        items.value = items.value.filterNot { it.localId == localId }
        return Result.success(Unit)
    }

    override suspend fun retryConflict(localId: String): Result<Unit> {
        retried += localId
        retryResult?.let { return it }
        items.value = items.value.map {
            if (it.localId == localId) {
                it.copy(
                    syncStatus = if (it.serverId == null) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE,
                )
            } else {
                it
            }
        }
        return Result.success(Unit)
    }

    override suspend fun discardLocalChange(localId: String): Result<Unit> {
        discarded += localId
        discardResult?.let { return it }
        items.value = items.value.mapNotNull { tenant ->
            if (tenant.localId != localId) {
                tenant
            } else if (tenant.serverId == null) {
                null
            } else {
                tenant.copy(syncStatus = SyncStatus.SYNCED)
            }
        }
        return Result.success(Unit)
    }

    override suspend fun addDeposit(
        tenantLocalId: String,
        draft: SecurityDepositDraft,
        idempotencyKey: String?,
    ): Result<SecurityDeposit> {
        deposits += tenantLocalId to draft
        depositKeys += idempotencyKey
        depositGate?.await()
        addDepositResult?.let { return it }
        val existing = items.value.firstOrNull { it.localId == tenantLocalId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val created = SecurityDeposit(
            id = 900 + existing.deposits.size,
            kind = draft.kind,
            amount = draft.amount,
            date = draft.date,
            paymentType = draft.paymentType,
            reference = draft.reference,
        )
        items.value = items.value.map {
            if (it.localId == tenantLocalId) it.copy(deposits = it.deposits + created) else it
        }
        return Result.success(created)
    }

    override suspend fun renew(tenantLocalId: String): Result<Tenant> {
        renewed += tenantLocalId
        renewGate?.await()
        renewResult?.let { return it }
        val existing = items.value.firstOrNull { it.localId == tenantLocalId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val renewedTenant = existing.copy(
            renewalCount = existing.renewalCount + 1,
            status = TenantStatus.ACTIVE,
            syncStatus = SyncStatus.SYNCED,
        )
        items.value = items.value.map { if (it.localId == tenantLocalId) renewedTenant else it }
        return Result.success(renewedTenant)
    }

    override suspend fun terminate(
        tenantLocalId: String,
        draft: TenantTerminationDraft,
        idempotencyKey: String?,
    ): Result<TenantTerminationResult> {
        terminated += tenantLocalId to draft
        terminateKeys += idempotencyKey
        terminateGate?.await()
        terminateResult?.let { result ->
            result.getOrNull()?.let { ok ->
                items.value = items.value.map { if (it.localId == tenantLocalId) ok.tenant else it }
            }
            return result
        }
        val existing = items.value.firstOrNull { it.localId == tenantLocalId }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val refund = draft.refundDepositAmount?.trim()?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
            ?: BigDecimal.ZERO
        val newDeposits = if (refund > BigDecimal.ZERO) {
            existing.deposits + SecurityDeposit(
                id = 950 + existing.deposits.size,
                kind = SecurityDepositKind.REFUND,
                amount = refund.setScale(2).toPlainString(),
                date = draft.terminationDate,
                paymentType = draft.refundPaymentType ?: PaymentType.OTHER,
                reference = draft.refundReference,
            )
        } else {
            existing.deposits
        }
        val received = newDeposits
            .filter { it.kind == SecurityDepositKind.ENTRY }
            .fold(BigDecimal.ZERO) { acc, d -> acc.add(d.amount.toBigDecimal()) }
            .setScale(2)
        val refunded = newDeposits
            .filter { it.kind == SecurityDepositKind.REFUND }
            .fold(BigDecimal.ZERO) { acc, d -> acc.add(d.amount.toBigDecimal()) }
            .setScale(2)
        val depositNet = received.subtract(refunded).setScale(2)
        val terminatedTenant = existing.copy(
            terminationDate = draft.terminationDate,
            status = TenantStatus.TERMINATED,
            deposits = newDeposits,
            depositBalance = depositNet.toPlainString(),
            properties = existing.properties.map { prop ->
                val exit = if (prop.exitDate == null || prop.exitDate > draft.terminationDate) {
                    draft.terminationDate
                } else {
                    prop.exitDate
                }
                prop.copy(exitDate = exit)
            },
            syncStatus = SyncStatus.SYNCED,
        )
        items.value = items.value.map { if (it.localId == tenantLocalId) terminatedTenant else it }
        val finalRentBalance = BigDecimal("500000.00")
        val result = TenantTerminationResult(
            tenant = terminatedTenant,
            settlement = TerminationSettlement(
                terminationDate = draft.terminationDate,
                finalRentBalance = finalRentBalance,
                depositReceived = received,
                depositRefunded = refunded,
                depositNet = depositNet,
                netSettlement = finalRentBalance.subtract(depositNet).setScale(2),
                closedFutureRentsCount = 2,
                recalculatedRentsCount = 1,
                notes = draft.notes,
            ),
            releasedProperties = terminatedTenant.properties.map { prop ->
                ReleasedProperty(
                    propertyId = prop.propertyId,
                    propertyName = "Propiedad #${prop.propertyId}",
                    entryDate = prop.entryDate,
                    exitDate = prop.exitDate ?: draft.terminationDate,
                    status = Property.STATUS_VACANT,
                )
            },
        )
        return Result.success(result)
    }

    override suspend fun pullDelta(): Result<Unit> = Result.success(Unit)

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun findLocalIdByServerId(serverId: Int): String? {
        findGate?.await()
        return items.value.firstOrNull { it.serverId == serverId }?.localId
    }

    val deleteCheckCalls = mutableListOf<Int>()
    var deleteCheckResult: Result<DeleteCheck>? = null
    var duplicateWarningResult: DuplicateWarning? = null

    override suspend fun deleteCheck(serverId: Int): Result<DeleteCheck> {
        deleteCheckCalls += serverId
        return deleteCheckResult ?: Result.success(
            DeleteCheck(resource = "tenant", id = serverId, name = "", blocked = false),
        )
    }

    override suspend fun duplicateWarning(localId: String?, draft: TenantDraft): DuplicateWarning? =
        duplicateWarningResult
}

class FakeSearchRepository(
    initialLocal: SearchResults = SearchResults(),
    initialNear: List<ContractNearRenewal> = emptyList(),
) : SearchRepository {
    private val localState = MutableStateFlow(initialLocal)
    private val nearState = MutableStateFlow(initialNear)
    val observedQueries = mutableListOf<String>()
    val remoteCalls = mutableListOf<String>()
    val refreshCalls = mutableListOf<Int>()
    var remoteResult: Result<SearchResults> = Result.success(SearchResults())
    var refreshResult: Result<List<ContractNearRenewal>>? = null
    var remoteGate: CompletableDeferred<Unit>? = null

    override fun observeLocalResults(query: String): Flow<SearchResults> {
        observedQueries += query
        return localState
    }

    override suspend fun searchRemote(query: String): Result<SearchResults> {
        remoteCalls += query
        remoteGate?.await()
        return remoteResult
    }

    override fun observeNearRenewal(days: Int): Flow<List<ContractNearRenewal>> = nearState

    override suspend fun refreshNearRenewal(days: Int): Result<List<ContractNearRenewal>> {
        refreshCalls += days
        val result = refreshResult ?: Result.success(nearState.value)
        result.getOrNull()?.let { nearState.value = it }
        return result
    }

    fun setLocal(results: SearchResults) {
        localState.value = results
    }

    fun setNear(contracts: List<ContractNearRenewal>) {
        nearState.value = contracts
    }
}

class FakeNetworkMonitor(initialOnline: Boolean = true) : NetworkMonitor {
    private val state = MutableStateFlow(initialOnline)
    override val isOnline: StateFlow<Boolean> = state.asStateFlow()

    override fun currentOnline(): Boolean = state.value

    fun setOnline(online: Boolean) {
        state.value = online
    }
}

class MemoryRentFilterStorage(initial: RentPeriodFilter? = null) : RentFilterStorage {
    private val state = MutableStateFlow(initial)
    val writes = mutableListOf<RentPeriodFilter>()

    override val period: Flow<RentPeriodFilter?> = state

    override suspend fun read(): RentPeriodFilter? = state.value

    override suspend fun write(year: Int, month: Int) {
        val next = RentPeriodFilter(year, month)
        writes += next
        state.value = next
    }

    override suspend fun clear() {
        state.value = null
    }
}

fun sampleRentSummary(
    id: Int = 101,
    tenantId: Int = 21,
    tenantName: String = "Inquilino Centro",
    term: Long = 2026120100L,
    periodStart: String = "2026-12-01",
    periodEnd: String = "2026-12-31",
    dueDate: String = "2026-12-05",
    preTaxAmount: BigDecimal = BigDecimal("1500000.00"),
    charges: BigDecimal = BigDecimal("100000.00"),
    debts: BigDecimal = BigDecimal("0.00"),
    discount: BigDecimal = BigDecimal("0.00"),
    vat: BigDecimal = BigDecimal("0.00"),
    balance: BigDecimal = BigDecimal("0.00"),
    grandTotal: BigDecimal = BigDecimal("1600000.00"),
    payment: BigDecimal = BigDecimal("0.00"),
    remaining: BigDecimal = grandTotal.subtract(payment),
    status: RentStatus = RentStatus.UNPAID,
): RentSummary = RentSummary(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = (term / 1_000_000L).toInt(),
    month = ((term % 1_000_000L) / 10_000L).toInt(),
    periodStart = periodStart,
    periodEnd = periodEnd,
    dueDate = dueDate,
    preTaxAmount = preTaxAmount,
    charges = charges,
    debts = debts,
    discount = discount,
    vat = vat,
    balance = balance,
    grandTotal = grandTotal,
    payment = payment,
    remaining = remaining,
    status = status,
)

fun sampleRentDetail(
    id: Int = 101,
    tenantId: Int = 21,
    tenantName: String = "Inquilino Centro",
    term: Long = 2026120100L,
    status: RentStatus = RentStatus.UNPAID,
    grandTotal: BigDecimal = BigDecimal("1600000.00"),
    payment: BigDecimal = BigDecimal("0.00"),
    remaining: BigDecimal = grandTotal.subtract(payment),
    debts: List<RentLineItem> = emptyList(),
    discounts: List<RentLineItem> = emptyList(),
    payments: List<RentPayment> = emptyList(),
): RentDetail = RentDetail(
    id = id,
    tenantId = tenantId,
    tenantName = tenantName,
    term = term,
    year = (term / 1_000_000L).toInt(),
    month = ((term % 1_000_000L) / 10_000L).toInt(),
    periodStart = "2026-12-01",
    periodEnd = "2026-12-31",
    dueDate = "2026-12-05",
    status = status,
    preTaxAmounts = listOf(
        RentLineItem(
            id = 1,
            kind = RentLineKind.PRE_TAX,
            source = RentLineSource.CONTRACT,
            description = "Depto Centro",
            amount = BigDecimal("1500000.00"),
            propertyId = 5,
        ),
    ),
    charges = listOf(
        RentLineItem(
            id = 2,
            kind = RentLineKind.CHARGE,
            source = RentLineSource.CONTRACT,
            description = "Expensas",
            amount = BigDecimal("100000.00"),
            propertyId = 5,
        ),
    ),
    debts = debts,
    discounts = discounts,
    vats = emptyList(),
    payments = payments,
    total = RentTotal(
        preTaxAmount = BigDecimal("1500000.00"),
        charges = BigDecimal("100000.00"),
        debts = debts.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) },
        discount = discounts.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) },
        vat = BigDecimal("0.00"),
        balance = BigDecimal("0.00"),
        grandTotal = grandTotal,
        payment = payment,
        remaining = remaining,
    ),
)

class FakeRentRepository(
    initialSummaries: List<RentSummary> = emptyList(),
    initialDetails: List<RentDetail> = emptyList(),
) : RentRepository {
    private val summaries = MutableStateFlow(initialSummaries)
    private val details = MutableStateFlow(initialDetails.associateBy { it.tenantId to it.term })

    val monthRefreshes = mutableListOf<Triple<Int, Int, RentStatus?>>()
    val tenantRefreshes = mutableListOf<Int>()
    val detailRefreshes = mutableListOf<Pair<Int, Long>>()
    val recordedPayments = mutableListOf<Triple<Int, Long, RentPaymentDraft>>()
    val recordedPaymentKeys = mutableListOf<String?>()
    val adjustedRents = mutableListOf<Triple<Int, Long, RentAdjustmentsDraft>>()
    val adjustedRentKeys = mutableListOf<String?>()

    var refreshMonthResult: Result<RentMonthTotals>? = null
    var refreshTenantResult: Result<List<RentSummary>>? = null
    var refreshDetailResult: Result<RentDetail>? = null
    var recordPaymentResult: Result<RentDetail>? = null
    var adjustRentResult: Result<RentDetail>? = null

    override fun observeMonthlyRents(
        year: Int,
        month: Int,
        status: RentStatus?,
    ): Flow<List<RentSummary>> = summaries.map { list ->
        list.filter { item ->
            item.year == year && item.month == month && (status == null || item.status == status)
        }
    }

    override fun observeTenantRents(tenantId: Int): Flow<List<RentSummary>> =
        summaries.map { list -> list.filter { it.tenantId == tenantId } }

    override fun observeRentDetail(tenantId: Int, term: Long): Flow<RentDetail?> =
        details.map { it[tenantId to term] }

    override suspend fun refreshMonthlyRents(
        year: Int,
        month: Int,
        status: RentStatus?,
    ): Result<RentMonthTotals> {
        monthRefreshes += Triple(year, month, status)
        return refreshMonthResult ?: Result.success(
            RentMonthTotals.fromItems(
                summaries.value.filter { it.year == year && it.month == month && (status == null || it.status == status) },
            ),
        )
    }

    override suspend fun refreshTenantRents(tenantId: Int): Result<List<RentSummary>> {
        tenantRefreshes += tenantId
        return refreshTenantResult ?: Result.success(summaries.value.filter { it.tenantId == tenantId })
    }

    override suspend fun refreshRentDetail(tenantId: Int, term: Long): Result<RentDetail> {
        detailRefreshes += tenantId to term
        refreshDetailResult?.let { return it }
        val found = details.value[tenantId to term]
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        return Result.success(found)
    }

    override suspend fun recordPayment(
        tenantId: Int,
        term: Long,
        draft: RentPaymentDraft,
        idempotencyKey: String?,
    ): Result<RentDetail> {
        recordedPayments += Triple(tenantId, term, draft)
        recordedPaymentKeys += idempotencyKey
        recordPaymentResult?.let { result ->
            result.getOrNull()?.let { updated ->
                details.value = details.value + ((tenantId to term) to updated)
                updateSummaryFromDetail(updated)
            }
            return result
        }
        val current = details.value[tenantId to term]
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val amount = draft.amount.toBigDecimal()
        val nextPaid = current.total.payment.add(amount)
        val nextRemaining = current.total.grandTotal.subtract(nextPaid)
        val nextStatus = if (nextRemaining <= BigDecimal.ZERO) RentStatus.PAID else RentStatus.PARTIALLY_PAID
        val newPayment = RentPayment(
            id = 500 + current.payments.size,
            date = draft.date,
            amount = amount,
            paymentType = draft.paymentType,
            reference = draft.reference,
        )
        val updated = current.copy(
            status = nextStatus,
            payments = current.payments + newPayment,
            total = current.total.copy(payment = nextPaid, remaining = nextRemaining),
        )
        details.value = details.value + ((tenantId to term) to updated)
        updateSummaryFromDetail(updated)
        return Result.success(updated)
    }

    override suspend fun adjustRent(
        tenantId: Int,
        term: Long,
        draft: RentAdjustmentsDraft,
        idempotencyKey: String?,
    ): Result<RentDetail> {
        adjustedRents += Triple(tenantId, term, draft)
        adjustedRentKeys += idempotencyKey
        adjustRentResult?.let { result ->
            result.getOrNull()?.let { updated ->
                details.value = details.value + ((tenantId to term) to updated)
                updateSummaryFromDetail(updated)
            }
            return result
        }
        val current = details.value[tenantId to term]
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val nextDebts = if (draft.debts != null) {
            current.debts.filter { it.source != RentLineSource.MANUAL } +
                draft.debts.mapIndexed { index, item ->
                    RentLineItem(
                        id = 700 + index,
                        kind = RentLineKind.DEBT,
                        source = RentLineSource.MANUAL,
                        description = item.description,
                        amount = item.amount.toBigDecimal().setScale(2),
                        propertyId = item.propertyId,
                    )
                }
        } else {
            current.debts
        }
        val nextDiscounts = if (draft.discounts != null) {
            current.discounts.filter { it.source != RentLineSource.MANUAL } +
                draft.discounts.mapIndexed { index, item ->
                    RentLineItem(
                        id = 800 + index,
                        kind = RentLineKind.DISCOUNT,
                        source = RentLineSource.MANUAL,
                        description = item.description,
                        amount = item.amount.toBigDecimal().setScale(2),
                        propertyId = item.propertyId,
                    )
                }
        } else {
            current.discounts
        }
        val debtsTotal = nextDebts.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }.setScale(2)
        val discountTotal = nextDiscounts.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }.setScale(2)
        val nextGrandTotal = current.total.preTaxAmount
            .add(current.total.charges)
            .add(debtsTotal)
            .subtract(discountTotal)
            .add(current.total.vat)
            .add(current.total.balance)
            .setScale(2)
        val nextRemaining = nextGrandTotal.subtract(current.total.payment).setScale(2)
        val nextStatus = if (nextRemaining <= BigDecimal.ZERO) {
            RentStatus.PAID
        } else if (current.total.payment > BigDecimal.ZERO) {
            RentStatus.PARTIALLY_PAID
        } else {
            RentStatus.UNPAID
        }
        val updated = current.copy(
            status = nextStatus,
            debts = nextDebts,
            discounts = nextDiscounts,
            total = current.total.copy(
                debts = debtsTotal,
                discount = discountTotal,
                grandTotal = nextGrandTotal,
                remaining = nextRemaining,
            ),
        )
        details.value = details.value + ((tenantId to term) to updated)
        updateSummaryFromDetail(updated)
        return Result.success(updated)
    }

    private fun updateSummaryFromDetail(detail: RentDetail) {
        summaries.value = summaries.value.map { item ->
            if (item.tenantId == detail.tenantId && item.term == detail.term) {
                item.copy(
                    debts = detail.total.debts,
                    discount = detail.total.discount,
                    grandTotal = detail.total.grandTotal,
                    status = detail.status,
                    payment = detail.total.payment,
                    remaining = detail.total.remaining,
                )
            } else {
                item
            }
        }
    }

    override suspend fun pullDelta(): Result<Unit> = Result.success(Unit)

    override suspend fun applyPull(
        response: SyncPullResponseDto,
        sessionId: Long,
        expectedGeneration: Long?,
        expectedOnlineEpoch: Long?,
    ): Result<Unit> = Result.success(Unit)
}

fun sampleSummary(
    year: Int = 2026,
    month: Int = 12,
    total: Int = 3,
    occupied: Int = 2,
    vacant: Int = 1,
    occupancyRate: String = "66.67",
    expected: String = "1500000.00",
    collected: String = "1000000.00",
    pending: String = "500000.00",
    nearRenewal: List<ContractNearRenewal> = emptyList(),
    topDebtors: List<TopDebtor> = listOf(
        TopDebtor(
            tenantId = 1,
            tenantName = "Ana",
            totalDebt = "500000.00",
            monthsOwed = 2,
            propertyNames = listOf("Depto A"),
        ),
    ),
): DashboardSummary = DashboardSummary(
    period = DashboardPeriod(year = year, month = month),
    properties = DashboardProperties(
        total = total,
        occupied = occupied,
        vacant = vacant,
        occupancyRate = occupancyRate,
    ),
    month = DashboardMonth(expected = expected, collected = collected, pending = pending),
    nearRenewal = nearRenewal,
    topDebtors = topDebtors,
)

fun sampleTodos(): List<DashboardTodo> = listOf(
    DashboardTodo(key = "setup_contract", label = "Crear una plantilla de contrato", completed = true, blocked = false, optional = false),
    DashboardTodo(key = "setup_property", label = "Crear una propiedad", completed = false, blocked = false, optional = false),
    DashboardTodo(key = "setup_tenant", label = "Crear un inquilino", completed = false, blocked = true, optional = false),
    DashboardTodo(key = "setup_email", label = "Configurar el correo SMTP", completed = false, blocked = false, optional = true),
)

fun sampleActivity(
    year: Int = 2026,
    tenantName: String = "Ana",
    tenantId: Int = 1,
    reference: String? = "C-1",
): AnnualActivity = AnnualActivity(
    year = year,
    tenants = listOf(
        ActivityTenant(
            tenantId = tenantId,
            tenantName = tenantName,
            reference = reference,
            months = (1..12).map { month ->
                ActivityMonth(
                    month = month,
                    total = if (month == 1) "1500000.00" else "0.00",
                    paid = if (month == 1) "1000000.00" else "0.00",
                    balance = if (month == 1) "500000.00" else "0.00",
                )
            },
        ),
    ),
)

class FakeDashboardRepository(
    initialSummary: DashboardSummary? = null,
    initialTodos: List<DashboardTodo> = emptyList(),
    initialActivity: Map<Int, AnnualActivity> = emptyMap(),
    initialPendingOps: Int = 0,
) : DashboardRepository {
    private val summaryState = MutableStateFlow(initialSummary)
    private val todosState = MutableStateFlow(initialTodos)
    private val activityState = MutableStateFlow(initialActivity)
    private val pendingState = MutableStateFlow(initialPendingOps)

    val summaryRefreshes = mutableListOf<Int>()
    val todoRefreshes = mutableListOf<Unit>()
    val activityRefreshes = mutableListOf<Int>()
    var refreshSummaryResult: Result<DashboardSummary>? = null
    var refreshTodosResult: Result<List<DashboardTodo>>? = null
    var refreshActivityResult: Result<AnnualActivity>? = null
    var refreshGate: CompletableDeferred<Unit>? = null

    override fun observeSummary(): Flow<DashboardSummary?> = summaryState

    override suspend fun refreshSummary(days: Int): Result<DashboardSummary> {
        summaryRefreshes += days
        refreshGate?.await()
        val result = refreshSummaryResult ?: Result.success(summaryState.value ?: sampleSummary())
        result.getOrNull()?.let { summaryState.value = it }
        return result
    }

    override fun observeTodos(): Flow<List<DashboardTodo>> = todosState

    override suspend fun refreshTodos(): Result<List<DashboardTodo>> {
        todoRefreshes += Unit
        refreshGate?.await()
        val result = refreshTodosResult ?: Result.success(todosState.value)
        result.getOrNull()?.let { todosState.value = it }
        return result
    }

    override fun observeActivity(year: Int): Flow<AnnualActivity?> =
        activityState.map { activityByYear -> activityByYear[year] }

    override suspend fun refreshActivity(year: Int): Result<AnnualActivity> {
        activityRefreshes += year
        refreshGate?.await()
        val result = refreshActivityResult ?: Result.success(
            activityState.value[year] ?: sampleActivity(year = year),
        )
        result.getOrNull()?.let { activity ->
            activityState.value = activityState.value + (year to activity)
        }
        return result
    }

    override fun observePendingOps(): Flow<Int> = pendingState

    fun setSummary(summary: DashboardSummary?) {
        summaryState.value = summary
    }

    fun setTodos(todos: List<DashboardTodo>) {
        todosState.value = todos
    }

    fun setActivity(year: Int, activity: AnnualActivity?) {
        activityState.value = if (activity == null) {
            activityState.value - year
        } else {
            activityState.value + (year to activity)
        }
    }

    fun setPendingOps(count: Int) {
        pendingState.value = count
    }
}

class FakeExportRepository : ExportRepository {
    val downloads = mutableListOf<Pair<CsvReport, Int>>()
    var result: Result<File>? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun downloadCsv(report: CsvReport, year: Int): Result<File> {
        downloads += report to year
        gate?.await()
        return result ?: Result.success(File("/tmp/deptos-exports/${report.wire}-$year.csv"))
    }
}

class FakeEmailRepository(
    initial: List<EmailLog> = emptyList(),
) : EmailRepository {
    private val flow = MutableStateFlow(initial)
    var refreshResult: Result<Unit> = Result.success(Unit)
    var sendResult: Result<EmailLog>? = null
    var testSmtpResult: Result<Unit> = Result.success(Unit)
    var refreshCalls = 0
    var refreshGate: CompletableDeferred<Unit>? = null
    var sendGate: CompletableDeferred<Unit>? = null
    val observedTenants = mutableListOf<Int?>()
    val refreshTenants = mutableListOf<Int?>()
    val sent = mutableListOf<EmailSendRequest>()
    val testSmtpCalls = mutableListOf<String?>()

    fun setEmails(emails: List<EmailLog>) {
        flow.value = emails
    }

    override fun observeEmails(tenantId: Int?): Flow<List<EmailLog>> {
        observedTenants += tenantId
        return flow.map { list ->
            if (tenantId == null) list else list.filter { it.tenantId == tenantId }
        }
    }

    override suspend fun refresh(tenantId: Int?): Result<Unit> {
        refreshCalls += 1
        refreshTenants += tenantId
        refreshGate?.await()
        return refreshResult
    }

    override suspend fun send(request: EmailSendRequest): Result<EmailLog> {
        sent += request
        sendGate?.await()
        val result = sendResult ?: Result.success(
            EmailLog(
                id = sent.size,
                realmId = 10,
                tenantId = request.tenantId,
                templateId = request.templateId,
                documentId = request.documentId,
                toEmail = request.toEmail,
                subject = request.subject,
                body = request.body,
                kind = request.kind,
                status = EmailStatus.SENT,
            ),
        )
        result.getOrNull()?.let { log -> flow.value = flow.value + log }
        return result
    }

    override suspend fun testSmtp(toEmail: String?): Result<Unit> {
        testSmtpCalls += toEmail
        return testSmtpResult
    }
}

class FakeTemplateRepository(initial: List<Template> = emptyList()) : TemplateRepository {
    private val flow = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    var refreshResult: Result<Unit> = Result.success(Unit)
    var createError: Throwable? = null
    var updateResult: Result<Template>? = null
    var deleteResult: Result<Unit>? = null
    var refreshGate: CompletableDeferred<Unit>? = null
    var createGate: CompletableDeferred<Unit>? = null
    var updateGate: CompletableDeferred<Unit>? = null
    var deleteGate: CompletableDeferred<Unit>? = null
    val observedQueries = mutableListOf<Pair<String, TemplateKind?>>()
    val created = mutableListOf<TemplateDraft>()
    val updated = mutableListOf<Pair<Int, TemplateDraft>>()
    val deleted = mutableListOf<Int>()
    var refreshCalls = 0

    fun setTemplates(templates: List<Template>) {
        flow.value = templates
    }

    override fun observeTemplates(query: String, kind: TemplateKind?): Flow<List<Template>> {
        observedQueries += query to kind
        return flow.map { list ->
            val trimmed = query.trim()
            list.filter { kind == null || it.kind == kind }
                .filter {
                    trimmed.isEmpty() ||
                        it.name.contains(trimmed, ignoreCase = true) ||
                        it.description.orEmpty().contains(trimmed, ignoreCase = true) ||
                        it.text.orEmpty().contains(trimmed, ignoreCase = true)
                }
        }
    }

    override fun observeAll(): Flow<List<Template>> = flow

    override suspend fun refresh(): Result<Unit> {
        refreshCalls += 1
        refreshGate?.await()
        return refreshResult
    }

    override suspend fun create(draft: TemplateDraft): Result<Template> {
        created += draft
        createGate?.await()
        createError?.let { return Result.failure(it) }
        val template = Template(
            id = nextId++,
            realmId = 10,
            name = draft.name,
            description = draft.description,
            kind = draft.kind,
            text = draft.text,
        )
        flow.value = flow.value + template
        return Result.success(template)
    }

    override suspend fun update(id: Int, draft: TemplateDraft): Result<Template> {
        updated += id to draft
        updateGate?.await()
        updateResult?.let { return it }
        val existing = flow.value.firstOrNull { it.id == id }
        val template = (existing ?: Template(id = id, realmId = 10, name = draft.name, kind = draft.kind))
            .copy(
                name = draft.name,
                description = draft.description,
                kind = draft.kind,
                text = draft.text,
            )
        flow.value = flow.value.filterNot { it.id == id } + template
        return Result.success(template)
    }

    override suspend fun delete(id: Int): Result<Unit> {
        deleted += id
        deleteGate?.await()
        deleteResult?.let { return it }
        flow.value = flow.value.filterNot { it.id == id }
        return Result.success(Unit)
    }

    override suspend fun applyPull(templates: List<TemplateDto>, removedIds: List<Int>) {
        flow.value = flow.value.filterNot { it.id in removedIds }
    }
}

data class FakeDocumentUpload(
    val uri: Uri,
    val name: String,
    val tenantId: Int?,
    val expiryDate: String?,
)

class FakeDocumentRepository(initial: List<Document> = emptyList()) : DocumentRepository {
    private val flow = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    var refreshResult: Result<Unit> = Result.success(Unit)
    var createResult: Result<Document>? = null
    var uploadResult: Result<Document>? = null
    var deleteResult: Result<Unit>? = null
    var downloadResult: Result<File>? = null
    var createGate: CompletableDeferred<Unit>? = null
    var uploadGate: CompletableDeferred<Unit>? = null
    var deleteGate: CompletableDeferred<Unit>? = null
    var localFiles: MutableMap<Int, File> = mutableMapOf()
    var refreshCalls = mutableListOf<Int?>()
    val observedQueries = mutableListOf<Triple<Int?, com.deptos.android.domain.model.DocumentKind?, String>>()
    val createdText = mutableListOf<DocumentDraft>()
    val uploads = mutableListOf<FakeDocumentUpload>()
    val deleted = mutableListOf<Int>()
    val downloads = mutableListOf<Int>()

    override fun observeDocuments(
        tenantId: Int?,
        kind: com.deptos.android.domain.model.DocumentKind?,
        query: String,
    ): Flow<List<Document>> {
        observedQueries += Triple(tenantId, kind, query)
        return flow.map { list ->
            val trimmed = query.trim()
            list.filter { tenantId == null || it.tenantId == tenantId }
                .filter { kind == null || it.kind == kind }
                .filter {
                    trimmed.isEmpty() ||
                        it.name.contains(trimmed, ignoreCase = true) ||
                        it.text.orEmpty().contains(trimmed, ignoreCase = true)
                }
        }
    }

    override fun observeAll(): Flow<List<Document>> = flow

    override suspend fun refresh(tenantId: Int?): Result<Unit> {
        refreshCalls += tenantId
        return refreshResult
    }

    override suspend fun createText(draft: DocumentDraft): Result<Document> {
        createdText += draft
        createGate?.await()
        val explicit = createResult
        if (explicit != null && explicit.isFailure) return explicit
        val document = explicit?.getOrNull() ?: Document(
            id = nextId++,
            realmId = 10,
            tenantId = draft.tenantId,
            name = draft.name,
            kind = draft.kind,
            text = draft.text,
            expiryDate = draft.expiryDate,
        )
        flow.value = flow.value.filterNot { it.id == document.id } + document
        return Result.success(document)
    }

    override suspend fun uploadFile(
        uri: Uri,
        name: String,
        tenantId: Int?,
        expiryDate: String?,
    ): Result<Document> {
        uploads += FakeDocumentUpload(uri, name, tenantId, expiryDate)
        uploadGate?.await()
        val explicit = uploadResult
        if (explicit != null && explicit.isFailure) return explicit
        val document = explicit?.getOrNull() ?: Document(
            id = nextId++,
            realmId = 10,
            tenantId = tenantId,
            name = name,
            kind = com.deptos.android.domain.model.DocumentKind.FILE,
            mimeType = "application/pdf",
            expiryDate = expiryDate,
        )
        flow.value = flow.value.filterNot { it.id == document.id } + document
        return Result.success(document)
    }

    override suspend fun update(
        id: Int,
        name: String?,
        expiryDate: String?,
        text: String?,
    ): Result<Document> {
        val existing = flow.value.firstOrNull { it.id == id } ?: return Result.failure(
            com.deptos.android.core.network.ApiFailure.NotFound(),
        )
        val updated = existing.copy(
            name = name ?: existing.name,
            expiryDate = expiryDate ?: existing.expiryDate,
            text = text ?: existing.text,
        )
        flow.value = flow.value.filterNot { it.id == id } + updated
        return Result.success(updated)
    }

    override suspend fun delete(id: Int): Result<Unit> {
        deleted += id
        deleteGate?.await()
        deleteResult?.let { return it }
        flow.value = flow.value.filterNot { it.id == id }
        return Result.success(Unit)
    }

    override suspend fun download(document: Document): Result<File> {
        downloads += document.id
        return downloadResult ?: Result.success(localFile(document))
    }

    override fun localFile(document: Document): File =
        localFiles[document.id] ?: File("/tmp/deptos-documents/${document.name}")

    override suspend fun applyPull(
        documents: List<com.deptos.android.data.remote.dto.DocumentDto>,
        removedIds: List<Int>,
    ) {
        flow.value = flow.value.filterNot { it.id in removedIds }
    }
}

class FakePdfRepository : PdfRepository {
    val rentNotices = mutableListOf<Pair<Tenant, RentDetail>>()
    val receipts = mutableListOf<Pair<Tenant, RentDetail>>()
    val summaries = mutableListOf<Pair<Organization, Tenant>>()
    var result: Result<File>? = null

    override suspend fun rentNotice(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
    ): Result<File> {
        rentNotices += tenant to rent
        return result ?: Result.success(File("/tmp/deptos-pdfs/aviso-renta.pdf"))
    }

    override suspend fun paymentReceipt(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
        payment: RentPayment?,
    ): Result<File> {
        receipts += tenant to rent
        return result ?: Result.success(File("/tmp/deptos-pdfs/recibo-pago.pdf"))
    }

    override suspend fun contractSummary(
        organization: Organization,
        tenant: Tenant,
    ): Result<File> {
        summaries += organization to tenant
        return result ?: Result.success(File("/tmp/deptos-pdfs/resumen-contrato.pdf"))
    }
}

class FakeReminderRepository : ReminderRepository {
    val requests = mutableListOf<ReminderThresholds>()
    private val queued = ArrayDeque<Result<WhatsappReminders>>()
    var defaultResult: Result<WhatsappReminders> = Result.success(
        WhatsappReminders(
            thresholds = ReminderThresholds(),
            generatedAt = "2026-12-18T14:00:00Z",
            items = emptyList(),
        ),
    )
    var gate: CompletableDeferred<Unit>? = null

    fun enqueue(result: Result<WhatsappReminders>) {
        queued.addLast(result)
    }

    override suspend fun fetch(thresholds: ReminderThresholds): Result<WhatsappReminders> {
        requests += thresholds
        gate?.await()
        return queued.removeFirstOrNull() ?: defaultResult
    }
}

class FakePaymentMethodRepository(
    initial: List<PaymentMethod> = emptyList(),
) : PaymentMethodRepository {
    private val flow = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    val refreshCalls = mutableListOf<Boolean>()
    val created = mutableListOf<Pair<String, String?>>()
    val updates = mutableListOf<Triple<Int, String?, Boolean?>>()
    val deleted = mutableListOf<Int>()
    var refreshResult: Result<Unit> = Result.success(Unit)
    var createResult: Result<PaymentMethod>? = null
    var updateResult: Result<PaymentMethod>? = null
    var deleteResult: Result<Unit>? = null

    fun setMethods(methods: List<PaymentMethod>) {
        flow.value = methods
    }

    override fun observe(): Flow<List<PaymentMethod>> = flow

    override suspend fun refresh(includeInactive: Boolean): Result<Unit> {
        refreshCalls += includeInactive
        return refreshResult
    }

    override suspend fun create(name: String, code: String?): Result<PaymentMethod> {
        created += name to code
        createResult?.let { result ->
            result.getOrNull()?.let { method -> flow.value = flow.value + method }
            return result
        }
        val slug = code?.lowercase() ?: name.lowercase().replace(" ", "_")
        val method = PaymentMethod(
            id = nextId++,
            code = slug,
            name = name,
            isStandard = false,
            active = true,
        )
        flow.value = flow.value + method
        return Result.success(method)
    }

    override suspend fun update(id: Int, name: String?, active: Boolean?): Result<PaymentMethod> {
        updates += Triple(id, name, active)
        updateResult?.let { return it }
        val existing = flow.value.firstOrNull { it.id == id }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val updated = existing.copy(name = name?.trim() ?: existing.name, active = active ?: existing.active)
        flow.value = flow.value.map { if (it.id == id) updated else it }
        return Result.success(updated)
    }

    override suspend fun delete(id: Int): Result<Unit> {
        deleted += id
        deleteResult?.let { return it }
        flow.value = flow.value.filterNot { it.id == id }
        return Result.success(Unit)
    }
}

class FakeReceiptSeriesRepository(
    initial: List<ReceiptSeries> = emptyList(),
) : ReceiptSeriesRepository {
    private val flow = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    var refreshCalls = 0
    val created = mutableListOf<ReceiptSeriesDraft>()
    val updated = mutableListOf<Pair<Int, ReceiptSeriesDraft>>()
    val activeChanges = mutableListOf<Pair<Int, Boolean>>()
    val deleted = mutableListOf<Int>()
    var refreshResult: Result<Unit> = Result.success(Unit)
    var createResult: Result<ReceiptSeries>? = null
    var updateResult: Result<ReceiptSeries>? = null
    var setActiveResult: Result<ReceiptSeries>? = null
    var deleteResult: Result<Unit>? = null

    fun setSeries(series: List<ReceiptSeries>) {
        flow.value = series
    }

    override fun observe(): Flow<List<ReceiptSeries>> = flow

    override suspend fun refresh(): Result<Unit> {
        refreshCalls += 1
        return refreshResult
    }

    override suspend fun create(draft: ReceiptSeriesDraft): Result<ReceiptSeries> {
        created += draft
        createResult?.let { result ->
            result.getOrNull()?.let { created -> flow.value = flow.value + created }
            return result
        }
        val series = ReceiptSeries(
            id = nextId++,
            name = draft.name,
            prefix = draft.prefix,
            initialNumber = draft.initialNumber,
            currentNumber = null,
            nextNumber = draft.initialNumber,
            timbrado = draft.timbrado,
            validFrom = draft.validFrom,
            validUntil = draft.validUntil,
            active = draft.active,
        )
        flow.value = flow.value + series
        return Result.success(series)
    }

    override suspend fun update(id: Int, draft: ReceiptSeriesDraft): Result<ReceiptSeries> {
        updated += id to draft
        updateResult?.let { return it }
        val existing = flow.value.firstOrNull { it.id == id }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val next = existing.copy(
            name = draft.name,
            prefix = draft.prefix,
            initialNumber = draft.initialNumber,
            nextNumber = draft.initialNumber,
            timbrado = draft.timbrado,
            validFrom = draft.validFrom,
            validUntil = draft.validUntil,
            active = draft.active,
        )
        flow.value = flow.value.map { if (it.id == id) next else it }
        return Result.success(next)
    }

    override suspend fun setActive(id: Int, active: Boolean): Result<ReceiptSeries> {
        activeChanges += id to active
        setActiveResult?.let { return it }
        val existing = flow.value.firstOrNull { it.id == id }
            ?: return Result.failure(com.deptos.android.core.network.ApiFailure.NotFound())
        val next = existing.copy(active = active)
        flow.value = flow.value.map { if (it.id == id) next else it }
        return Result.success(next)
    }

    override suspend fun delete(id: Int): Result<Unit> {
        deleted += id
        deleteResult?.let { return it }
        flow.value = flow.value.filterNot { it.id == id }
        return Result.success(Unit)
    }
}
