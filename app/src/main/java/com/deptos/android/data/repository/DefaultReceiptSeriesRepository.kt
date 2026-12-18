package com.deptos.android.data.repository

import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.ReceiptSeriesCreateDto
import com.deptos.android.data.remote.dto.ReceiptSeriesUpdateDto
import com.deptos.android.domain.model.ReceiptSeries
import com.deptos.android.domain.model.ReceiptSeriesDraft
import com.deptos.android.domain.repository.ReceiptSeriesRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Singleton
class DefaultReceiptSeriesRepository @Inject constructor(
    private val api: DeptosApi,
) : ReceiptSeriesRepository {
    private val series = MutableStateFlow<List<ReceiptSeries>>(emptyList())

    override fun observe(): Flow<List<ReceiptSeries>> = series.asStateFlow()

    override suspend fun refresh(): Result<Unit> = apiCall {
        val fetched = api.receiptSeries()
        series.value = fetched.map { it.toDomain() }.sorted()
    }

    override suspend fun create(draft: ReceiptSeriesDraft): Result<ReceiptSeries> = apiCall {
        val dto = api.createReceiptSeries(
            ReceiptSeriesCreateDto(
                name = draft.name?.trim()?.takeIf { it.isNotEmpty() },
                prefix = draft.prefix.trim(),
                initialNumber = draft.initialNumber,
                timbrado = draft.timbrado?.trim()?.takeIf { it.isNotEmpty() },
                validFrom = draft.validFrom?.trim()?.takeIf { it.isNotEmpty() },
                validUntil = draft.validUntil?.trim()?.takeIf { it.isNotEmpty() },
                active = draft.active,
            ),
        )
        val created = dto.toDomain()
        series.update { existing ->
            (existing.filterNot { it.id == created.id } + created).sorted()
        }
        created
    }

    override suspend fun update(id: Int, draft: ReceiptSeriesDraft): Result<ReceiptSeries> = apiCall {
        val dto = api.updateReceiptSeries(
            id = id,
            body = ReceiptSeriesUpdateDto(
                name = draft.name?.trim(),
                prefix = draft.prefix.trim(),
                initialNumber = draft.initialNumber,
                timbrado = draft.timbrado?.trim(),
                validFrom = draft.validFrom?.trim()?.takeIf { it.isNotEmpty() },
                validUntil = draft.validUntil?.trim()?.takeIf { it.isNotEmpty() },
                active = draft.active,
            ),
        )
        val updated = dto.toDomain()
        series.update { existing ->
            (existing.filterNot { it.id == updated.id } + updated).sorted()
        }
        updated
    }

    override suspend fun setActive(id: Int, active: Boolean): Result<ReceiptSeries> = apiCall {
        val dto = api.updateReceiptSeries(id = id, body = ReceiptSeriesUpdateDto(active = active))
        val updated = dto.toDomain()
        series.update { existing ->
            (existing.filterNot { it.id == updated.id } + updated).sorted()
        }
        updated
    }

    override suspend fun delete(id: Int): Result<Unit> = apiCall {
        api.deleteReceiptSeries(id)
        series.update { existing -> existing.filterNot { it.id == id } }
    }

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private fun List<ReceiptSeries>.sorted(): List<ReceiptSeries> =
        sortedWith(compareBy<ReceiptSeries> { !it.active }.thenBy { it.prefix.lowercase() }.thenBy { it.id })
}
