package com.deptos.android.domain.repository

import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import kotlinx.coroutines.flow.Flow

interface DashboardRepository {
    fun observeSummary(): Flow<DashboardSummary?>

    suspend fun refreshSummary(days: Int = 7): Result<DashboardSummary>

    fun observeTodos(): Flow<List<DashboardTodo>>

    suspend fun refreshTodos(): Result<List<DashboardTodo>>

    fun observeActivity(year: Int): Flow<AnnualActivity?>

    suspend fun refreshActivity(year: Int): Result<AnnualActivity>

    fun observePendingOps(): Flow<Int>
}
