package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.SearchResultDto
import com.deptos.android.domain.model.SearchResults
import com.deptos.android.domain.model.SyncStatus
import java.util.UUID

internal fun SearchResultDto.toDomain(): SearchResults = SearchResults(
    properties = properties.map { dto ->
        dto.toEntity(localId = UUID.randomUUID().toString(), syncStatus = SyncStatus.SYNCED).toDomain()
    },
    leases = leases.map { dto ->
        dto.toEntity(localId = UUID.randomUUID().toString(), syncStatus = SyncStatus.SYNCED).toDomain()
    },
    tenants = tenants.map { it.toDomain() },
)
