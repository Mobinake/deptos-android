package com.deptos.android.data.repository

import androidx.room.withTransaction
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.local.DashboardActivityEntity
import com.deptos.android.data.local.DashboardCacheKeys
import com.deptos.android.data.local.DashboardDao
import com.deptos.android.data.local.DashboardSummaryEntity
import com.deptos.android.data.local.DashboardTodosEntity
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.DashboardActivityDto
import com.deptos.android.data.remote.dto.DashboardSummaryDto
import com.deptos.android.data.remote.dto.TodoListDto
import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import com.deptos.android.domain.repository.DashboardRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Cache offline-first del dashboard: Room es la fuente de lectura de la UI y cada refresh
 * de red persiste la respuesta antes de devolverla. Un payload corrupto se descarta en
 * lectura (la UI recibe `null`/lista vacía) y el siguiente refresh lo reemplaza.
 */
@Singleton
class DefaultDashboardRepository @Inject constructor(
    private val api: DeptosApi,
    private val db: DeptosDatabase,
    private val dao: DashboardDao,
    private val pendingSyncOpDao: PendingSyncOpDao,
    private val json: Json,
    private val syncState: SyncStateStorage,
    private val sessionTokens: SessionTokens = SessionTokens(),
) : DashboardRepository {
    override fun observeSummary(): Flow<DashboardSummary?> =
        dao.observeSummary().map { entity -> entity?.let(::decodeSummary) }

    override suspend fun refreshSummary(days: Int): Result<DashboardSummary> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        val dto = api.dashboardSummary(days = days)
        val summary = dto.toDomain()
        persistSummary(dto, sessionId, generation)
        summary
    }

    override fun observeTodos(): Flow<List<DashboardTodo>> =
        dao.observeTodos().map { entity -> entity?.let(::decodeTodos).orEmpty() }

    override suspend fun refreshTodos(): Result<List<DashboardTodo>> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        val dto = api.todos()
        val todos = dto.toDomain()
        persistTodos(dto, sessionId, generation)
        todos
    }

    override fun observeActivity(year: Int): Flow<AnnualActivity?> =
        dao.observeActivity(year).map { entity -> entity?.let(::decodeActivity) }

    override suspend fun refreshActivity(year: Int): Result<AnnualActivity> = apiCall {
        val sessionId = sessionTokens.sessionId
        val generation = syncState.generation()
        val dto = api.dashboardActivity(year)
        val activity = dto.toDomain()
        persistActivity(dto, sessionId, generation)
        activity
    }

    override fun observePendingOps(): Flow<Int> = pendingSyncOpDao.observeCount()

    private suspend fun persistSummary(dto: DashboardSummaryDto, sessionId: Long, generation: Long) {
        val entity = DashboardSummaryEntity(
            cacheKey = DashboardCacheKeys.SUMMARY,
            year = dto.period.year,
            month = dto.period.month,
            payloadJson = json.encodeToString(dto),
            updatedAt = System.currentTimeMillis(),
        )
        db.withTransaction {
            if (sessionActive(sessionId, generation)) dao.upsertSummary(entity)
        }
    }

    private suspend fun persistTodos(dto: TodoListDto, sessionId: Long, generation: Long) {
        val entity = DashboardTodosEntity(
            cacheKey = DashboardCacheKeys.TODOS,
            payloadJson = json.encodeToString(dto),
            updatedAt = System.currentTimeMillis(),
        )
        db.withTransaction {
            if (sessionActive(sessionId, generation)) dao.upsertTodos(entity)
        }
    }

    private suspend fun persistActivity(dto: DashboardActivityDto, sessionId: Long, generation: Long) {
        val entity = DashboardActivityEntity(
            year = dto.year,
            payloadJson = json.encodeToString(dto),
            updatedAt = System.currentTimeMillis(),
        )
        db.withTransaction {
            if (sessionActive(sessionId, generation)) dao.upsertActivity(entity)
        }
    }

    private fun decodeSummary(entity: DashboardSummaryEntity): DashboardSummary? =
        runCatching { json.decodeFromString<DashboardSummaryDto>(entity.payloadJson) }
            .getOrNull()
            ?.toDomain()

    private fun decodeTodos(entity: DashboardTodosEntity): List<DashboardTodo>? =
        runCatching { json.decodeFromString<TodoListDto>(entity.payloadJson) }
            .getOrNull()
            ?.toDomain()

    private fun decodeActivity(entity: DashboardActivityEntity): AnnualActivity? =
        runCatching { json.decodeFromString<DashboardActivityDto>(entity.payloadJson) }
            .getOrNull()
            ?.toDomain()

    private suspend fun sessionActive(sessionId: Long, generation: Long): Boolean =
        sessionTokens.sessionId == sessionId && syncState.generation() == generation

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }
}
