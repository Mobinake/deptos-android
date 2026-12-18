package com.deptos.android.domain.repository

import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.domain.model.ReceiptSeriesDraft
import kotlinx.coroutines.flow.Flow

interface ReceiptSeriesRepository {
    fun observe(): Flow<List<ReceiptSeries>>

    suspend fun refresh(): Result<Unit>

    suspend fun create(draft: ReceiptSeriesDraft): Result<ReceiptSeries>

    suspend fun update(id: Int, draft: ReceiptSeriesDraft): Result<ReceiptSeries>

    suspend fun setActive(id: Int, active: Boolean): Result<ReceiptSeries>

    suspend fun delete(id: Int): Result<Unit>
}
