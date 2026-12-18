package com.deptos.android.data.repository

import com.deptos.android.core.network.SessionTokens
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

@Singleton
class DefaultReceiptSeriesRepository @Inject constructor(
    private val api: DeptosApi,
    private val tokens: SessionTokens,
) : ReceiptSeriesRepository {
    private data class Cached(val sessionId: Long, val items: List<ReceiptSeries>)

    private val cache = MutableStateFlow(Cached(tokens.sessionId, emptyList()))

    override fun observe(): Flow<List<ReceiptSeries>> =
        combine(cache, tokens.session) { cached, sessionId ->
            if (cached.sessionId == sessionId) cached.items else emptyList()
        }

    override suspend fun refresh(): Result<Unit> = apiCall {
        val sessionId = tokens.sessionId
        val fetched = api.receiptSeries().map { it.toDomain() }
        val fetchedIds = fetched.mapTo(HashSet()) { it.id }
        writeForSession(sessionId) { existing ->
            val retained = existing.filter { !it.active && it.id !in fetchedIds }
            (fetched + retained).sorted()
        }
    }

    override suspend fun create(draft: ReceiptSeriesDraft): Result<ReceiptSeries> = apiCall {
        val sessionId = tokens.sessionId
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
        writeForSession(sessionId) { existing ->
            (existing.filterNot { it.id == created.id } + created).sorted()
        }
        created
    }

    override suspend fun update(id: Int, draft: ReceiptSeriesDraft): Result<ReceiptSeries> = apiCall {
        val sessionId = tokens.sessionId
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
        writeForSession(sessionId) { existing ->
            (existing.filterNot { it.id == updated.id } + updated).sorted()
        }
        updated
    }

    override suspend fun setActive(id: Int, active: Boolean): Result<ReceiptSeries> = apiCall {
        val sessionId = tokens.sessionId
        val dto = api.updateReceiptSeries(id = id, body = ReceiptSeriesUpdateDto(active = active))
        val updated = dto.toDomain()
        writeForSession(sessionId) { existing ->
            (existing.filterNot { it.id == updated.id } + updated).sorted()
        }
        updated
    }

    override suspend fun delete(id: Int): Result<Unit> = apiCall {
        val sessionId = tokens.sessionId
        api.deleteReceiptSeries(id)
        writeForSession(sessionId) { existing -> existing.filterNot { it.id == id } }
    }

    private fun writeForSession(
        sessionId: Long,
        transform: (List<ReceiptSeries>) -> List<ReceiptSeries>,
    ) {
        cache.update { cached ->
            if (tokens.sessionId != sessionId) {
                cached
            } else {
                val current = if (cached.sessionId == sessionId) cached.items else emptyList()
                Cached(sessionId, transform(current))
            }
        }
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
