package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.ActivityTenantDto
import com.deptos.android.data.remote.dto.ContractNearRenewalDto
import com.deptos.android.data.remote.dto.DashboardActivityDto
import com.deptos.android.data.remote.dto.DashboardSummaryDto
import com.deptos.android.data.remote.dto.TodoListDto
import com.deptos.android.domain.model.ActivityMonth
import com.deptos.android.domain.model.ActivityTenant
import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.DashboardMonth
import com.deptos.android.domain.model.DashboardPeriod
import com.deptos.android.domain.model.DashboardProperties
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import com.deptos.android.domain.model.TopDebtor

internal fun ContractNearRenewalDto.toDomain(): ContractNearRenewal = ContractNearRenewal(
    tenantServerId = tenantId,
    tenantLocalId = null,
    tenantName = tenantName,
    reference = reference,
    endDate = endDate,
    daysRemaining = daysRemaining,
    propertyNames = propertyNames,
)

internal fun DashboardSummaryDto.toDomain(): DashboardSummary = DashboardSummary(
    period = DashboardPeriod(year = period.year, month = period.month),
    properties = DashboardProperties(
        total = properties.total,
        occupied = properties.occupied,
        vacant = properties.vacant,
        occupancyRate = properties.occupancyRate,
    ),
    month = DashboardMonth(
        expected = month.expected,
        collected = month.collected,
        pending = month.pending,
    ),
    nearRenewal = nearRenewal.map { it.toDomain() },
    topDebtors = topDebtors.map { dto ->
        TopDebtor(
            tenantId = dto.tenantId,
            tenantName = dto.tenantName,
            totalDebt = dto.totalDebt,
            monthsOwed = dto.monthsOwed,
            propertyNames = dto.propertyNames,
        )
    },
)

internal fun TodoListDto.toDomain(): List<DashboardTodo> = items.map { dto ->
    DashboardTodo(
        key = dto.key,
        label = dto.label,
        completed = dto.completed,
        blocked = dto.blocked,
        optional = dto.optional,
    )
}

internal fun DashboardActivityDto.toDomain(): AnnualActivity = AnnualActivity(
    year = year,
    tenants = tenants.map { it.toDomain() },
)

internal fun ActivityTenantDto.toDomain(): ActivityTenant = ActivityTenant(
    tenantId = tenantId,
    tenantName = tenantName,
    reference = reference,
    months = months.map { dto ->
        ActivityMonth(
            month = dto.month,
            total = dto.total,
            paid = dto.paid,
            balance = dto.balance,
        )
    },
)
