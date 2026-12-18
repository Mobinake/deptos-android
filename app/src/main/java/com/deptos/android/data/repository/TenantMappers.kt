package com.deptos.android.data.repository

import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.SecurityDepositEntity
import com.deptos.android.data.local.TenantContactEntity
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.local.TenantEntity
import com.deptos.android.data.local.TenantPropertyEntity
import com.deptos.android.data.local.TenantWithChildren
import com.deptos.android.domain.model.Property
import com.deptos.android.data.remote.dto.ExpenseDto
import com.deptos.android.data.remote.dto.ReleasedPropertyDto
import com.deptos.android.data.remote.dto.SecurityDepositCreateDto
import com.deptos.android.data.remote.dto.SecurityDepositDto
import com.deptos.android.data.remote.dto.TenantContactDto
import com.deptos.android.data.remote.dto.TenantContactWriteDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.data.remote.dto.TenantPropertyDto
import com.deptos.android.data.remote.dto.TenantPropertyWriteDto
import com.deptos.android.data.remote.dto.TenantTerminateRequest
import com.deptos.android.data.remote.dto.TenantTerminationResponseDto
import com.deptos.android.data.remote.dto.TenantWriteDto
import com.deptos.android.data.remote.dto.TerminationSettlementDto
import com.deptos.android.domain.model.Expense
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.ReleasedProperty
import com.deptos.android.domain.model.SecurityDeposit
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantContact
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantProperty
import com.deptos.android.domain.model.TenantPropertyDraft
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.domain.model.TenantTerminationDraft
import com.deptos.android.domain.model.TenantTerminationResult
import com.deptos.android.domain.model.TerminationSettlement
import java.math.RoundingMode
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.buildJsonObject

private val expenseJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

internal fun TenantEntity.toDomainBasic(): Tenant = Tenant(
    localId = localId,
    serverId = serverId,
    reference = reference,
    leaseId = leaseId,
    name = name,
    isCompany = isCompany,
    company = company,
    manager = manager,
    legalForm = legalForm,
    taxId = taxId,
    capital = capital,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    beginDate = beginDate,
    endDate = endDate,
    terminationDate = terminationDate,
    isVat = isVat,
    vatRatio = vatRatio,
    discount = discount,
    expectedSecurityDeposit = expectedSecurityDeposit,
    renewalCount = renewalCount,
    lastRenewedAt = lastRenewedAt,
    status = TenantStatus.fromWire(status),
    depositBalance = depositBalance,
    syncStatus = SyncStatus.fromWire(syncStatus),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TenantWithChildren.toDomain(): Tenant = tenant.toDomainBasic().copy(
    contacts = contacts.sortedBy { it.id }.map { it.toDomain() },
    properties = properties.sortedBy { it.id }.map { it.toDomain() },
    deposits = deposits.sortedBy { it.id }.map { it.toDomain() },
)

internal fun TenantContactEntity.toDomain(): TenantContact = TenantContact(
    id = serverId,
    name = name,
    email = email,
    phone1 = phone1,
    phone2 = phone2,
)

internal fun TenantPropertyEntity.toDomain(): TenantProperty = TenantProperty(
    id = serverId,
    propertyId = propertyId,
    rent = rent,
    expenses = decodeExpenses(expensesJson),
    entryDate = entryDate,
    exitDate = exitDate,
)

internal fun SecurityDepositEntity.toDomain(): SecurityDeposit = SecurityDeposit(
    id = serverId,
    kind = SecurityDepositKind.fromWire(kind),
    amount = amount,
    date = date,
    paymentType = PaymentType.fromWire(paymentType),
    reference = reference,
    paymentMethodCode = paymentMethod,
    paymentMethodLabel = paymentMethodLabel,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun SecurityDepositDto.toDomain(): SecurityDeposit = SecurityDeposit(
    id = id,
    kind = SecurityDepositKind.fromWire(kind),
    amount = amount,
    date = date,
    paymentType = PaymentType.fromWire(paymentType),
    reference = reference,
    paymentMethodCode = paymentMethod,
    paymentMethodLabel = paymentMethodLabel,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TenantDraft.toEntity(localId: String, now: String, syncStatus: SyncStatus): TenantEntity =
    TenantEntity(
        localId = localId,
        serverId = null,
        reference = reference.tenantCleanOrNull(),
        leaseId = leaseId,
        name = name.trim(),
        isCompany = isCompany,
        company = company.tenantCleanOrNull(),
        manager = manager.tenantCleanOrNull(),
        legalForm = legalForm.tenantCleanOrNull(),
        taxId = taxId.tenantCleanOrNull(),
        capital = capital.tenantCleanOrNull(),
        street1 = street1.tenantCleanOrNull(),
        street2 = street2.tenantCleanOrNull(),
        zipCode = zipCode.tenantCleanOrNull(),
        city = city.tenantCleanOrNull(),
        state = state.tenantCleanOrNull(),
        country = country.tenantCleanOrNull(),
        beginDate = beginDate.trim(),
        endDate = endDate.trim(),
        terminationDate = null,
        isVat = isVat,
        vatRatio = vatRatio.trim().ifEmpty { "0" },
        discount = discount.trim().ifEmpty { "0" },
        expectedSecurityDeposit = expectedSecurityDeposit.tenantCleanOrNull(),
        renewalCount = 0,
        lastRenewedAt = null,
        status = TenantStatus.ACTIVE.wire,
        depositBalance = "0.00",
        syncStatus = syncStatus.wire,
        createdAt = now,
        updatedAt = now,
    )

internal fun TenantDraft.applyTo(existing: TenantEntity): TenantEntity = existing.copy(
    reference = reference.tenantCleanOrNull(),
    leaseId = leaseId,
    name = name.trim(),
    isCompany = isCompany,
    company = company.tenantCleanOrNull(),
    manager = manager.tenantCleanOrNull(),
    legalForm = legalForm.tenantCleanOrNull(),
    taxId = taxId.tenantCleanOrNull(),
    capital = capital.tenantCleanOrNull(),
    street1 = street1.tenantCleanOrNull(),
    street2 = street2.tenantCleanOrNull(),
    zipCode = zipCode.tenantCleanOrNull(),
    city = city.tenantCleanOrNull(),
    state = state.tenantCleanOrNull(),
    country = country.tenantCleanOrNull(),
    beginDate = beginDate.trim(),
    endDate = endDate.trim(),
    isVat = isVat,
    vatRatio = vatRatio.trim().ifEmpty { "0" },
    discount = discount.trim().ifEmpty { "0" },
    expectedSecurityDeposit = expectedSecurityDeposit.tenantCleanOrNull(),
)

internal fun TenantDraft.toContactEntities(localId: String): List<TenantContactEntity> =
    contacts.map { contact ->
        TenantContactEntity(
            tenantLocalId = localId,
            name = contact.name.trim(),
            email = contact.email.tenantCleanOrNull(),
            phone1 = contact.phone1.tenantCleanOrNull(),
            phone2 = contact.phone2.tenantCleanOrNull(),
        )
    }

internal fun TenantDraft.toPropertyEntities(localId: String): List<TenantPropertyEntity> =
    properties.map { property ->
        TenantPropertyEntity(
            tenantLocalId = localId,
            propertyId = property.propertyId,
            rent = property.rent.trim(),
            expensesJson = encodeExpenses(property.expenses),
            entryDate = property.entryDate.tenantCleanOrNull(),
            exitDate = property.exitDate.tenantCleanOrNull(),
        )
    }

internal fun TenantDraft.toPatchJson(json: Json, existing: TenantWithChildren): JsonObject {
    val current = existing.toWriteDto()
    val next = toWriteDto()
    return buildJsonObject {
        putDiff("reference", current.reference, next.reference)
        putDiff("lease_id", current.leaseId, next.leaseId)
        putDiffValue("name", current.name, next.name)
        putDiff("is_company", current.isCompany, next.isCompany)
        putDiff("company", current.company, next.company)
        putDiff("manager", current.manager, next.manager)
        putDiff("legal_form", current.legalForm, next.legalForm)
        putDiff("tax_id", current.taxId, next.taxId)
        putDiff("capital", current.capital, next.capital)
        putDiff("street1", current.street1, next.street1)
        putDiff("street2", current.street2, next.street2)
        putDiff("zip_code", current.zipCode, next.zipCode)
        putDiff("city", current.city, next.city)
        putDiff("state", current.state, next.state)
        putDiff("country", current.country, next.country)
        putDiffValue("begin_date", current.beginDate, next.beginDate)
        putDiffValue("end_date", current.endDate, next.endDate)
        putDiff("is_vat", current.isVat, next.isVat)
        putDiffValue("vat_ratio", current.vatRatio, next.vatRatio)
        putDiffValue("discount", current.discount, next.discount)
        putDiff(
            "expected_security_deposit",
            current.expectedSecurityDeposit,
            next.expectedSecurityDeposit,
        )
        if (next.contacts != current.contacts) {
            put(
                "contacts",
                json.encodeToJsonElement(
                    ListSerializer(TenantContactWriteDto.serializer()),
                    next.contacts,
                ),
            )
        }
        if (next.properties != current.properties) {
            put(
                "properties",
                json.encodeToJsonElement(
                    ListSerializer(TenantPropertyWriteDto.serializer()),
                    next.properties,
                ),
            )
        }
    }
}

internal fun TenantDraft.toWriteDto(): TenantWriteDto = TenantWriteDto(
    reference = reference.tenantCleanOrNull(),
    leaseId = leaseId,
    name = name.trim(),
    isCompany = isCompany,
    company = company.tenantCleanOrNull(),
    manager = manager.tenantCleanOrNull(),
    legalForm = legalForm.tenantCleanOrNull(),
    taxId = taxId.tenantCleanOrNull(),
    capital = capital.tenantCleanOrNull(),
    street1 = street1.tenantCleanOrNull(),
    street2 = street2.tenantCleanOrNull(),
    zipCode = zipCode.tenantCleanOrNull(),
    city = city.tenantCleanOrNull(),
    state = state.tenantCleanOrNull(),
    country = country.tenantCleanOrNull(),
    beginDate = beginDate.trim(),
    endDate = endDate.trim(),
    isVat = isVat,
    vatRatio = vatRatio.trim().ifEmpty { "0" },
    discount = discount.trim().ifEmpty { "0" },
    expectedSecurityDeposit = expectedSecurityDeposit.tenantCleanOrNull(),
    contacts = contacts.map {
        TenantContactWriteDto(
            name = it.name.trim(),
            email = it.email.tenantCleanOrNull(),
            phone1 = it.phone1.tenantCleanOrNull(),
            phone2 = it.phone2.tenantCleanOrNull(),
        )
    },
    properties = properties.map {
        TenantPropertyWriteDto(
            propertyId = it.propertyId,
            rent = it.rent.trim(),
            expenses = it.expenses.map { expense ->
                ExpenseDto(
                    title = expense.title.trim(),
                    amount = expense.amount.trim(),
                    beginDate = expense.beginDate.tenantCleanOrNull(),
                    endDate = expense.endDate.tenantCleanOrNull(),
                )
            },
            entryDate = it.entryDate.tenantCleanOrNull(),
            exitDate = it.exitDate.tenantCleanOrNull(),
        )
    },
)

internal fun TenantWithChildren.toWriteDto(): TenantWriteDto = TenantWriteDto(
    reference = tenant.reference,
    leaseId = tenant.leaseId,
    name = tenant.name,
    isCompany = tenant.isCompany,
    company = tenant.company,
    manager = tenant.manager,
    legalForm = tenant.legalForm,
    taxId = tenant.taxId,
    capital = tenant.capital,
    street1 = tenant.street1,
    street2 = tenant.street2,
    zipCode = tenant.zipCode,
    city = tenant.city,
    state = tenant.state,
    country = tenant.country,
    beginDate = tenant.beginDate,
    endDate = tenant.endDate,
    isVat = tenant.isVat,
    vatRatio = tenant.vatRatio,
    discount = tenant.discount,
    expectedSecurityDeposit = tenant.expectedSecurityDeposit,
    contacts = contacts.sortedBy { it.id }.map {
        TenantContactWriteDto(
            name = it.name,
            email = it.email,
            phone1 = it.phone1,
            phone2 = it.phone2,
        )
    },
    properties = properties.sortedBy { it.id }.map { property ->
        TenantPropertyWriteDto(
            propertyId = property.propertyId,
            rent = property.rent,
            expenses = decodeExpenses(property.expensesJson).map { expense ->
                ExpenseDto(expense.title, expense.amount, expense.beginDate, expense.endDate)
            },
            entryDate = property.entryDate,
            exitDate = property.exitDate,
        )
    },
)

internal fun TenantWithChildren.toServerDto(): TenantDto = TenantDto(
    id = tenant.serverId ?: 0,
    reference = tenant.reference,
    leaseId = tenant.leaseId,
    name = tenant.name,
    isCompany = tenant.isCompany,
    company = tenant.company,
    manager = tenant.manager,
    legalForm = tenant.legalForm,
    taxId = tenant.taxId,
    capital = tenant.capital,
    street1 = tenant.street1,
    street2 = tenant.street2,
    zipCode = tenant.zipCode,
    city = tenant.city,
    state = tenant.state,
    country = tenant.country,
    beginDate = tenant.beginDate,
    endDate = tenant.endDate,
    terminationDate = tenant.terminationDate,
    isVat = tenant.isVat,
    vatRatio = tenant.vatRatio,
    discount = tenant.discount,
    expectedSecurityDeposit = tenant.expectedSecurityDeposit,
    renewalCount = tenant.renewalCount,
    lastRenewedAt = tenant.lastRenewedAt,
    status = tenant.status,
    contacts = contacts.map {
        TenantContactDto(
            id = it.serverId ?: 0,
            name = it.name,
            email = it.email,
            phone1 = it.phone1,
            phone2 = it.phone2,
        )
    },
    properties = properties.map {
        TenantPropertyDto(
            id = it.serverId ?: 0,
            propertyId = it.propertyId,
            rent = it.rent,
            expenses = decodeExpenses(it.expensesJson).map { expense ->
                ExpenseDto(expense.title, expense.amount, expense.beginDate, expense.endDate)
            },
            entryDate = it.entryDate,
            exitDate = it.exitDate,
        )
    },
    deposits = deposits.map {
        SecurityDepositDto(
            id = it.serverId ?: 0,
            kind = it.kind,
            amount = it.amount,
            date = it.date,
            paymentType = it.paymentType,
            reference = it.reference,
            paymentMethod = it.paymentMethod,
            paymentMethodLabel = it.paymentMethodLabel,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
        )
    },
    depositBalance = tenant.depositBalance,
    createdAt = tenant.createdAt,
    updatedAt = tenant.updatedAt,
)

internal fun TenantDto.toDomain(): Tenant = Tenant(
    localId = "remote-$id",
    serverId = id,
    reference = reference,
    leaseId = leaseId,
    name = name,
    isCompany = isCompany,
    company = company,
    manager = manager,
    legalForm = legalForm,
    taxId = taxId,
    capital = capital,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    beginDate = beginDate,
    endDate = endDate,
    terminationDate = terminationDate,
    isVat = isVat,
    vatRatio = vatRatio,
    discount = discount,
    expectedSecurityDeposit = expectedSecurityDeposit,
    renewalCount = renewalCount,
    lastRenewedAt = lastRenewedAt,
    status = TenantStatus.fromWire(status),
    contacts = contacts.map { contact ->
        TenantContact(
            id = contact.id,
            name = contact.name,
            email = contact.email,
            phone1 = contact.phone1,
            phone2 = contact.phone2,
        )
    },
    properties = properties.map { property ->
        TenantProperty(
            id = property.id,
            propertyId = property.propertyId,
            rent = property.rent,
            expenses = property.expenses.map { expense ->
                Expense(
                    title = expense.title,
                    amount = expense.amount,
                    beginDate = expense.beginDate,
                    endDate = expense.endDate,
                )
            },
            entryDate = property.entryDate,
            exitDate = property.exitDate,
        )
    },
    deposits = deposits.map { deposit ->
        SecurityDeposit(
            id = deposit.id,
            kind = SecurityDepositKind.fromWire(deposit.kind),
            amount = deposit.amount,
            date = deposit.date,
            paymentType = PaymentType.fromWire(deposit.paymentType),
            reference = deposit.reference,
            paymentMethodCode = deposit.paymentMethod,
            paymentMethodLabel = deposit.paymentMethodLabel,
            createdAt = deposit.createdAt,
            updatedAt = deposit.updatedAt,
        )
    },
    depositBalance = depositBalance,
    syncStatus = SyncStatus.SYNCED,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TenantDto.toEntity(localId: String, syncStatus: SyncStatus): TenantEntity = TenantEntity(
    localId = localId,
    serverId = id,
    reference = reference,
    leaseId = leaseId,
    name = name,
    isCompany = isCompany,
    company = company,
    manager = manager,
    legalForm = legalForm,
    taxId = taxId,
    capital = capital,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    beginDate = beginDate,
    endDate = endDate,
    terminationDate = terminationDate,
    isVat = isVat,
    vatRatio = vatRatio,
    discount = discount,
    expectedSecurityDeposit = expectedSecurityDeposit,
    renewalCount = renewalCount,
    lastRenewedAt = lastRenewedAt,
    status = status,
    depositBalance = depositBalance,
    syncStatus = syncStatus.wire,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TenantDto.toContactEntities(localId: String): List<TenantContactEntity> =
    contacts.map {
        TenantContactEntity(
            tenantLocalId = localId,
            serverId = it.id,
            name = it.name,
            email = it.email,
            phone1 = it.phone1,
            phone2 = it.phone2,
        )
    }

internal fun TenantDto.toPropertyEntities(localId: String): List<TenantPropertyEntity> =
    properties.map {
        TenantPropertyEntity(
            tenantLocalId = localId,
            serverId = it.id,
            propertyId = it.propertyId,
            rent = it.rent,
            expensesJson = encodeExpenses(
                it.expenses.map { expense ->
                    Expense(expense.title, expense.amount, expense.beginDate, expense.endDate)
                },
            ),
            entryDate = it.entryDate,
            exitDate = it.exitDate,
        )
    }

internal fun TenantDto.toDepositEntities(localId: String): List<SecurityDepositEntity> =
    deposits.map { deposit ->
        SecurityDepositEntity(
            tenantLocalId = localId,
            serverId = deposit.id,
            kind = deposit.kind,
            amount = deposit.amount,
            date = deposit.date,
            paymentType = deposit.paymentType ?: PaymentType.OTHER.wire,
            reference = deposit.reference,
            paymentMethod = deposit.paymentMethod,
            paymentMethodLabel = deposit.paymentMethodLabel,
            createdAt = deposit.createdAt,
            updatedAt = deposit.updatedAt,
        )
    }

internal fun SecurityDepositDto.toEntity(localId: String): SecurityDepositEntity = SecurityDepositEntity(
    tenantLocalId = localId,
    serverId = id,
    kind = kind,
    amount = amount,
    date = date,
    paymentType = paymentType ?: PaymentType.OTHER.wire,
    reference = reference,
    paymentMethod = paymentMethod,
    paymentMethodLabel = paymentMethodLabel,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun SecurityDepositDraft.toCreateDto(): SecurityDepositCreateDto {
    val customMethod = paymentMethod?.trim()?.takeIf { it.isNotEmpty() }
    return SecurityDepositCreateDto(
        kind = kind.wire,
        amount = amount.trim(),
        date = date.trim(),
        paymentType = if (customMethod == null) paymentType.wire else null,
        paymentMethod = customMethod,
        reference = reference.tenantCleanOrNull(),
    )
}

internal fun TenantTerminationDraft.toTerminateRequest(): TenantTerminateRequest {
    val cleanRefund = refundDepositAmount.tenantCleanOrNull()
    val scaledRefund = cleanRefund?.let {
        MoneyFormat.parse(it).setScale(2, RoundingMode.HALF_UP).toPlainString()
    }
    val hasPositiveRefund = scaledRefund != null && MoneyFormat.parse(scaledRefund) > MoneyFormat.ZERO
    return TenantTerminateRequest(
        terminationDate = terminationDate.trim(),
        refundDepositAmount = scaledRefund,
        refundPaymentType = if (hasPositiveRefund) refundPaymentType?.wire else null,
        refundReference = if (hasPositiveRefund) refundReference.tenantCleanOrNull() else null,
        notes = notes.tenantCleanOrNull(),
    )
}

internal fun TerminationSettlementDto.toDomain(): TerminationSettlement = TerminationSettlement(
    terminationDate = terminationDate,
    finalRentBalance = MoneyFormat.parse(finalRentBalance),
    depositReceived = MoneyFormat.parse(depositReceived),
    depositRefunded = MoneyFormat.parse(depositRefunded),
    depositNet = MoneyFormat.parse(depositNet),
    netSettlement = MoneyFormat.parse(netSettlement),
    closedFutureRentsCount = closedFutureRentsCount,
    recalculatedRentsCount = recalculatedRentsCount,
    notes = notes,
)

internal fun ReleasedPropertyDto.toDomain(): ReleasedProperty = ReleasedProperty(
    propertyId = propertyId,
    propertyName = propertyName,
    entryDate = entryDate,
    exitDate = exitDate,
    status = status,
)

internal fun TenantTerminationResponseDto.toDomain(localId: String): TenantTerminationResult =
    TenantTerminationResult(
        tenant = tenant.toDomain().copy(localId = localId),
        settlement = settlement.toDomain(),
        releasedProperties = releasedProperties.map { it.toDomain() },
    )

private fun encodeExpenses(expenses: List<Expense>): String =
    expenseJson.encodeToString(
        expenses.map { ExpenseDto(it.title, it.amount, it.beginDate, it.endDate) },
    )

private fun decodeExpenses(raw: String): List<Expense> =
    runCatching {
        expenseJson.decodeFromString<List<ExpenseDto>>(raw).map {
            Expense(it.title, it.amount, it.beginDate, it.endDate)
        }
    }.getOrDefault(emptyList())

private fun String?.tenantCleanOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private const val SQLITE_MAX_BIND_PARAMS = 500

internal suspend fun syncPropertyStatuses(
    propertyDao: PropertyDao,
    tenantDao: TenantDao,
    propertyIds: Collection<Int>,
) {
    val distinctIds = propertyIds.distinct()
    if (distinctIds.isEmpty()) return
    val occupiedIds = distinctIds
        .chunked(SQLITE_MAX_BIND_PARAMS)
        .flatMap { chunk -> tenantDao.activeOccupiedPropertyIds(chunk) }
        .toSet()
    val (occupied, vacant) = distinctIds.partition { it in occupiedIds }
    occupied.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
        propertyDao.updateStatusForServerIds(chunk, Property.STATUS_OCCUPIED)
    }
    vacant.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
        propertyDao.updateStatusForServerIds(chunk, Property.STATUS_VACANT)
    }
}
