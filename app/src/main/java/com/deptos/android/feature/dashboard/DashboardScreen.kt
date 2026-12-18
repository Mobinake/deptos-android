package com.deptos.android.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.ContractNearRenewal
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.domain.model.DashboardTodo
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.TopDebtor
import com.deptos.android.feature.help.HelpStep
import com.deptos.android.feature.help.HelpUiState
import com.deptos.android.feature.help.HelpViewModel
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.messageText

@Composable
fun DashboardScreen(
    onOpenTenant: (String?) -> Unit,
    onOpenHelpStep: (HelpStep) -> Unit = {},
    onOpenActivity: () -> Unit,
    onOpenReminders: (() -> Unit)? = null,
    viewModel: DashboardViewModel = hiltViewModel(),
    helpViewModel: HelpViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val helpState by helpViewModel.uiState.collectAsStateWithLifecycle()
    val openTenantRequest = state.openTenantRequest
    LaunchedEffect(openTenantRequest) {
        if (openTenantRequest != null) {
            onOpenTenant(openTenantRequest.localId)
            viewModel.consumeOpenTenant()
        }
    }
    state.pendingRenew?.let { contract ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRenew,
            title = { Text(stringResource(R.string.dashboard_renew)) },
            text = { Text(stringResource(R.string.dashboard_renew_confirm, contract.tenantName)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmRenew,
                    enabled = !state.renewing,
                ) {
                    Text(stringResource(R.string.dashboard_renew_confirm_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelRenew,
                    enabled = !state.renewing,
                ) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FirstStepsCard(
            state = helpState,
            onToggle = helpViewModel::toggleCollapsed,
            onOpenStep = onOpenHelpStep,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onOpenActivity,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.dashboard_activity_button))
            }
            Button(
                onClick = viewModel::refresh,
                enabled = !state.refreshing,
            ) {
                Text(
                    stringResource(
                        if (state.refreshing) R.string.dashboard_refreshing else R.string.dashboard_refresh,
                    ),
                )
            }
        }
        if (onOpenReminders != null) {
            OutlinedButton(
                onClick = onOpenReminders,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.reminders_open))
            }
        }
        if (state.pendingOps > 0) {
            Text(
                text = stringResource(R.string.dashboard_pending_ops, state.pendingOps),
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        state.renewedTenantName?.let {
            Text(
                text = stringResource(R.string.dashboard_renewed),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = viewModel::clearError) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            }
        }
        if (state.loading && state.summary == null) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else {
            val summary = state.summary
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (summary != null) {
                    item(key = "summary") { SummaryCard(summary, state.currencySymbol) }
                } else if (!state.summaryLoading) {
                    item(key = "summary-empty") {
                        Text(
                            text = stringResource(R.string.dashboard_summary_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.todos.isNotEmpty()) {
                    item(key = "todos-title") {
                        SectionTitle(stringResource(R.string.dashboard_todos_title))
                    }
                    items(state.todos, key = { "todo-${it.key}" }) { todo ->
                        TodoRow(todo)
                    }
                }
                item(key = "contracts-title") {
                    SectionTitle(stringResource(R.string.dashboard_section_title))
                }
                if (state.contracts.isEmpty()) {
                    item(key = "contracts-empty") {
                        Text(
                            text = stringResource(R.string.dashboard_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(
                        state.contracts,
                        key = { "contract-${it.tenantServerId ?: it.tenantLocalId}-${it.endDate}" },
                    ) { contract ->
                        ContractCard(
                            contract = contract,
                            canWrite = state.canWrite,
                            renewing = state.renewing,
                            onRenew = { viewModel.requestRenew(contract) },
                            onView = { viewModel.openTenant(contract) },
                        )
                    }
                }
                val debtors = summary?.topDebtors.orEmpty()
                if (debtors.isNotEmpty()) {
                    item(key = "debtors-title") {
                        SectionTitle(stringResource(R.string.dashboard_debtors_title))
                    }
                    items(debtors, key = { "debtor-${it.tenantId}" }) { debtor ->
                        DebtorCard(debtor, state.currencySymbol)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SummaryCard(summary: DashboardSummary, currencySymbol: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SectionTitle(stringResource(R.string.dashboard_summary_properties_title))
            Text(stringResource(R.string.dashboard_properties_total, summary.properties.total))
            Text(stringResource(R.string.dashboard_properties_occupied, summary.properties.occupied))
            Text(stringResource(R.string.dashboard_properties_vacant, summary.properties.vacant))
            Text(stringResource(R.string.dashboard_occupancy_rate, summary.properties.occupancyRate))
            Text(
                text = stringResource(
                    R.string.dashboard_summary_month_title,
                    summary.period.year,
                    summary.period.month,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(stringResource(R.string.dashboard_month_expected, money(summary.month.expected, currencySymbol)))
            Text(stringResource(R.string.dashboard_month_collected, money(summary.month.collected, currencySymbol)))
            Text(
                stringResource(R.string.dashboard_month_pending, money(summary.month.pending, currencySymbol)),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun TodoRow(todo: DashboardTodo) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = todo.completed, onCheckedChange = null, enabled = false)
            Column(modifier = Modifier.weight(1f)) {
                Text(todo.label, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = todoStatusLabel(todo),
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        todo.completed -> MaterialTheme.colorScheme.primary
                        todo.blocked -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun todoStatusLabel(todo: DashboardTodo): String = stringResource(
    when {
        todo.completed -> R.string.dashboard_todo_completed
        todo.blocked -> R.string.dashboard_todo_blocked
        todo.optional -> R.string.dashboard_todo_optional
        else -> R.string.dashboard_todo_pending
    },
)

@Composable
private fun DebtorCard(debtor: TopDebtor, currencySymbol: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(debtor.tenantName, style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(
                    R.string.dashboard_debt_tenant,
                    money(debtor.totalDebt, currencySymbol),
                    debtor.monthsOwed,
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (debtor.propertyNames.isNotEmpty()) {
                Text(
                    stringResource(R.string.dashboard_properties, debtor.propertyNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun FirstStepsCard(
    state: HelpUiState,
    onToggle: () -> Unit,
    onOpenStep: (HelpStep) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.first_steps_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(
                            R.string.first_steps_progress,
                            state.completedCount,
                            state.totalCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = onToggle) {
                    Text(
                        stringResource(
                            if (state.collapsed) {
                                R.string.first_steps_expand
                            } else {
                                R.string.first_steps_collapse
                            },
                        ),
                    )
                }
            }
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!state.collapsed) {
                state.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (step.completed) "✓" else "○",
                            color = if (step.completed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = stringResource(step.step.titleRes),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onOpenStep(step.step) }) {
                            Text(
                                stringResource(
                                    if (step.completed) {
                                        R.string.first_steps_review
                                    } else {
                                        R.string.first_steps_go
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContractCard(
    contract: ContractNearRenewal,
    canWrite: Boolean,
    renewing: Boolean,
    onRenew: () -> Unit,
    onView: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(contract.tenantName, style = MaterialTheme.typography.titleMedium)
            Text(
                text = if (contract.daysRemaining == 0) {
                    stringResource(R.string.dashboard_days_remaining_today)
                } else {
                    stringResource(R.string.dashboard_days_remaining, contract.daysRemaining)
                },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
            contract.reference?.takeIf { it.isNotBlank() }?.let {
                Text(stringResource(R.string.dashboard_reference, it), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                stringResource(R.string.dashboard_end_date, formatDisplayDate(contract.endDate)),
                style = MaterialTheme.typography.bodySmall,
            )
            if (contract.propertyNames.isNotEmpty()) {
                Text(
                    stringResource(R.string.dashboard_properties, contract.propertyNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canWrite && !contract.tenantLocalId.isNullOrBlank()) {
                    Button(
                        onClick = onRenew,
                        enabled = !renewing,
                    ) {
                        Text(
                            stringResource(
                                if (renewing) R.string.dashboard_renewing else R.string.dashboard_renew,
                            ),
                        )
                    }
                }
                OutlinedButton(onClick = onView, enabled = !renewing) {
                    Text(stringResource(R.string.dashboard_view))
                }
            }
        }
    }
}

internal fun formatDashboardMoney(raw: String, currencySymbol: String): String =
    MoneyFormat.format(MoneyFormat.parse(raw), currencySymbol)

private fun money(raw: String, currencySymbol: String): String =
    formatDashboardMoney(raw, currencySymbol)
