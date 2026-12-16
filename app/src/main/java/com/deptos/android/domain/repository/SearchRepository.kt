package com.deptos.android.domain.repository

import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.SearchResults
import kotlinx.coroutines.flow.Flow

interface SearchRepository {
    fun observeLocalResults(query: String): Flow<SearchResults>

    suspend fun searchRemote(query: String): Result<SearchResults>

    fun observeNearRenewal(days: Int = 7): Flow<List<ContractNearRenewal>>

    suspend fun refreshNearRenewal(days: Int = 7): Result<List<ContractNearRenewal>>
}
