package com.deptos.android.domain.model

data class DashboardPeriod(
    val year: Int,
    val month: Int,
)

data class DashboardProperties(
    val total: Int,
    val occupied: Int,
    val vacant: Int,
    val occupancyRate: String,
)

data class DashboardMonth(
    val expected: String,
    val collected: String,
    val pending: String,
)

data class TopDebtor(
    val tenantId: Int,
    val tenantName: String,
    val totalDebt: String,
    val monthsOwed: Int,
    val propertyNames: List<String> = emptyList(),
)

data class DashboardSummary(
    val period: DashboardPeriod,
    val properties: DashboardProperties,
    val month: DashboardMonth,
    val nearRenewal: List<ContractNearRenewal> = emptyList(),
    val topDebtors: List<TopDebtor> = emptyList(),
)

data class DashboardTodo(
    val key: String,
    val label: String,
    val completed: Boolean,
    val blocked: Boolean,
    val optional: Boolean,
)

data class ActivityMonth(
    val month: Int,
    val total: String,
    val paid: String,
    val balance: String,
)

data class ActivityTenant(
    val tenantId: Int,
    val tenantName: String,
    val reference: String?,
    val months: List<ActivityMonth>,
)

data class AnnualActivity(
    val year: Int,
    val tenants: List<ActivityTenant>,
)

enum class CsvReport(val wire: String) {
    TENANTS_INCOMING("tenants-incoming"),
    TENANTS_OUTGOING("tenants-outgoing"),
    SETTLEMENTS("settlements"),
    ACCOUNTING("accounting"),
    ;

    companion object {
        fun fromWire(value: String?): CsvReport? = entries.firstOrNull { it.wire == value }
    }
}
