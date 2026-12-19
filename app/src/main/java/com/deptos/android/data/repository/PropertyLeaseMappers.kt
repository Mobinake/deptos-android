package com.deptos.android.data.repository

import com.deptos.android.data.local.LeaseEntity
import com.deptos.android.data.local.PropertyEntity
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.LeaseWriteDto
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.PropertyWriteDto
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.domain.model.SyncStatus
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

internal fun nowIso(): String = DateTimeFormatter.ISO_INSTANT.format(Instant.now())

internal fun maxIso(current: String?, candidate: String?): String? {
    if (candidate.isNullOrBlank()) return current
    if (current.isNullOrBlank()) return candidate
    val currentInstant = runCatching { Instant.parse(current) }.getOrNull()
    val candidateInstant = runCatching { Instant.parse(candidate) }.getOrNull()
    return if (currentInstant != null && candidateInstant != null) {
        if (candidateInstant.isAfter(currentInstant)) candidate else current
    } else if (candidate > current) {
        candidate
    } else {
        current
    }
}

internal fun PropertyEntity.toDomain(): Property = Property(
    localId = localId,
    serverId = serverId,
    name = name,
    type = PropertyKind.fromWire(type) ?: PropertyKind.APARTMENT,
    description = description,
    surface = surface,
    phone = phone,
    digicode = digicode,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    price = price,
    status = status,
    parentId = parentId,
    floor = floor,
    syncStatus = SyncStatus.fromWire(syncStatus),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun PropertyDraft.toEntity(localId: String, now: String, syncStatus: SyncStatus): PropertyEntity =
    PropertyEntity(
        localId = localId,
        serverId = null,
        name = name.trim(),
        type = type.wire,
        description = description.cleanOrNull(),
        surface = surface.cleanOrNull(),
        phone = phone.cleanOrNull(),
        digicode = digicode.cleanOrNull(),
        street1 = street1.cleanOrNull(),
        street2 = street2.cleanOrNull(),
        zipCode = zipCode.cleanOrNull(),
        city = city.cleanOrNull(),
        state = state.cleanOrNull(),
        country = country.cleanOrNull(),
        price = price.cleanOrNull(),
        status = Property.STATUS_VACANT,
        parentId = if (type == PropertyKind.BUILDING) null else parentId,
        floor = floor.cleanOrNull(),
        syncStatus = syncStatus.wire,
        createdAt = now,
        updatedAt = now,
    )

internal fun PropertyDraft.applyTo(existing: PropertyEntity): PropertyEntity = existing.copy(
    name = name.trim(),
    type = type.wire,
    description = description.cleanOrNull(),
    surface = surface.cleanOrNull(),
    phone = phone.cleanOrNull(),
    digicode = digicode.cleanOrNull(),
    street1 = street1.cleanOrNull(),
    street2 = street2.cleanOrNull(),
    zipCode = zipCode.cleanOrNull(),
    city = city.cleanOrNull(),
    state = state.cleanOrNull(),
    country = country.cleanOrNull(),
    price = price.cleanOrNull(),
    parentId = if (type == PropertyKind.BUILDING) null else parentId,
    floor = floor.cleanOrNull(),
)

internal fun PropertyDraft.toPatchJson(existing: PropertyEntity): JsonObject {
    val current = existing.toWriteDto()
    val next = toWriteDto()
    return buildJsonObject {
        putDiffValue("name", current.name, next.name)
        putDiffValue("type", current.type, next.type)
        putDiff("description", current.description, next.description)
        putDiff("surface", current.surface, next.surface)
        putDiff("phone", current.phone, next.phone)
        putDiff("digicode", current.digicode, next.digicode)
        putDiff("street1", current.street1, next.street1)
        putDiff("street2", current.street2, next.street2)
        putDiff("zip_code", current.zipCode, next.zipCode)
        putDiff("city", current.city, next.city)
        putDiff("state", current.state, next.state)
        putDiff("country", current.country, next.country)
        putDiff("price", current.price, next.price)
        putDiff("parent_id", current.parentId, next.parentId)
        putDiff("floor", current.floor, next.floor)
    }
}

internal fun LeaseDraft.toPatchJson(existing: LeaseEntity): JsonObject {
    val current = existing.toWriteDto()
    val next = toWriteDto()
    return buildJsonObject {
        putDiffValue("name", current.name, next.name)
        putDiff("description", current.description, next.description)
        putDiff("number_of_terms", current.numberOfTerms, next.numberOfTerms)
        putDiff("time_range", current.timeRange, next.timeRange)
        putDiff("active", current.active, next.active)
        putDiff("auto_renew", current.autoRenew, next.autoRenew)
    }
}

internal fun PropertyDraft.toWriteDto(): PropertyWriteDto = PropertyWriteDto(
    name = name.trim(),
    type = type.wire,
    description = description.cleanOrNull(),
    surface = surface.cleanOrNull(),
    phone = phone.cleanOrNull(),
    digicode = digicode.cleanOrNull(),
    street1 = street1.cleanOrNull(),
    street2 = street2.cleanOrNull(),
    zipCode = zipCode.cleanOrNull(),
    city = city.cleanOrNull(),
    state = state.cleanOrNull(),
    country = country.cleanOrNull(),
    price = price.cleanOrNull(),
    parentId = if (type == PropertyKind.BUILDING) null else parentId,
    floor = floor.cleanOrNull(),
)

internal fun PropertyEntity.toWriteDto(): PropertyWriteDto = PropertyWriteDto(
    name = name,
    type = type,
    description = description,
    surface = surface,
    phone = phone,
    digicode = digicode,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    price = price,
    parentId = parentId,
    floor = floor,
)

internal fun PropertyEntity.toServerDto(): PropertyDto = PropertyDto(
    id = serverId ?: 0,
    name = name,
    type = type,
    description = description,
    surface = surface,
    phone = phone,
    digicode = digicode,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    price = price,
    status = status,
    parentId = parentId,
    floor = floor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun PropertyDto.toEntity(localId: String, syncStatus: SyncStatus): PropertyEntity = PropertyEntity(
    localId = localId,
    serverId = id,
    name = name,
    type = type,
    description = description,
    surface = surface,
    phone = phone,
    digicode = digicode,
    street1 = street1,
    street2 = street2,
    zipCode = zipCode,
    city = city,
    state = state,
    country = country,
    price = price,
    status = status,
    parentId = parentId,
    floor = floor,
    syncStatus = syncStatus.wire,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun LeaseEntity.toDomain(): Lease = Lease(
    localId = localId,
    serverId = serverId,
    name = name,
    description = description,
    numberOfTerms = numberOfTerms,
    timeRange = LeaseTimeRange.fromWire(timeRange) ?: LeaseTimeRange.MONTHS,
    active = active,
    autoRenew = autoRenew,
    syncStatus = SyncStatus.fromWire(syncStatus),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun LeaseDraft.toEntity(localId: String, now: String, syncStatus: SyncStatus): LeaseEntity =
    LeaseEntity(
        localId = localId,
        serverId = null,
        name = name.trim(),
        description = description.cleanOrNull(),
        numberOfTerms = numberOfTerms,
        timeRange = timeRange.wire,
        active = active,
        autoRenew = autoRenew,
        syncStatus = syncStatus.wire,
        createdAt = now,
        updatedAt = now,
    )

internal fun LeaseDraft.applyTo(existing: LeaseEntity): LeaseEntity = existing.copy(
    name = name.trim(),
    description = description.cleanOrNull(),
    numberOfTerms = numberOfTerms,
    timeRange = timeRange.wire,
    active = active,
    autoRenew = autoRenew,
)

internal fun LeaseDraft.toWriteDto(): LeaseWriteDto = LeaseWriteDto(
    name = name.trim(),
    description = description.cleanOrNull(),
    numberOfTerms = numberOfTerms,
    timeRange = timeRange.wire,
    active = active,
    autoRenew = autoRenew,
)

internal fun LeaseEntity.toWriteDto(): LeaseWriteDto = LeaseWriteDto(
    name = name,
    description = description,
    numberOfTerms = numberOfTerms,
    timeRange = timeRange,
    active = active,
    autoRenew = autoRenew,
)

internal fun LeaseEntity.toServerDto(): LeaseDto = LeaseDto(
    id = serverId ?: 0,
    name = name,
    description = description,
    numberOfTerms = numberOfTerms,
    timeRange = timeRange,
    active = active,
    autoRenew = autoRenew,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun LeaseDto.toEntity(localId: String, syncStatus: SyncStatus): LeaseEntity = LeaseEntity(
    localId = localId,
    serverId = id,
    name = name,
    description = description,
    numberOfTerms = numberOfTerms,
    timeRange = timeRange,
    active = active,
    autoRenew = autoRenew,
    syncStatus = syncStatus.wire,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun String?.cleanOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
