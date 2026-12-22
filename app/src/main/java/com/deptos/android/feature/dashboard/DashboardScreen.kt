package com.deptos.android.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import java.math.RoundingMode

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
    DashboardContent(
        state = state,
        helpState = helpState,
        onRefresh = viewModel::refresh,
        onToggleHelpCollapsed = helpViewModel::toggleCollapsed,
        onOpenHelpStep = onOpenHelpStep,
        onOpenActivity = onOpenActivity,
        onOpenReminders = onOpenReminders,
        onClearError = viewModel::clearError,
        onRequestRenew = viewModel::requestRenew,
        onConfirmRenew = viewModel::confirmRenew,
        onCancelRenew = viewModel::cancelRenew,
        onOpenContractTenant = viewModel::openTenant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardContent(
    state: DashboardUiState,
    helpState: HelpUiState,
    onRefresh: () -> Unit,
    onToggleHelpCollapsed: () -> Unit,
    onOpenHelpStep: (HelpStep) -> Unit,
    onOpenActivity: () -> Unit,
    onOpenReminders: (() -> Unit)?,
    onClearError: () -> Unit,
    onRequestRenew: (ContractNearRenewal) -> Unit,
    onConfirmRenew: () -> Unit,
    onCancelRenew: () -> Unit,
    onOpenContractTenant: (ContractNearRenewal) -> Unit,
) {
    val extended = DeptosExtendedTheme.colors
    val allStepsCompleted = helpState.totalCount > 0 && helpState.completedCount == helpState.totalCount
    var completedExpanded by rememberSaveable(allStepsCompleted) { mutableStateOf(false) }
    val firstStepsCollapsed = if (allStepsCompleted) !completedExpanded else helpState.collapsed
    val onToggleFirstSteps: () -> Unit = {
        if (allStepsCompleted) {
            completedExpanded = !completedExpanded
        } else {
            onToggleHelpCollapsed()
        }
    }

    state.pendingRenew?.let { contract ->
        AlertDialog(
            onDismissRequest = onCancelRenew,
            title = { Text(stringResource(R.string.dashboard_renew)) },
            text = { Text(stringResource(R.string.dashboard_renew_confirm, contract.tenantName)) },
            confirmButton = {
                TextButton(
                    onClick = onConfirmRenew,
                    enabled = !state.renewing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.dashboard_renew_confirm_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onCancelRenew,
                    enabled = !state.renewing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.loading && state.summary == null) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics { contentDescription = loadingDescription },
                )
            }
        } else {
            val summary = state.summary
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.pendingOps > 0) {
                    item(key = "pending-ops") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = extended.warningContainer,
                            contentColor = extended.onWarningContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.dashboard_pending_ops, state.pendingOps),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                state.renewedTenantName?.let {
                    item(key = "renewed") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = extended.successContainer,
                            contentColor = extended.onSuccessContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.dashboard_renewed),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                state.error?.let { error ->
                    item(key = "error") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = error.messageText(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                )
                                TextButton(
                                    onClick = onClearError,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.dashboard_cancel))
                                }
                            }
                        }
                    }
                }

                if (!allStepsCompleted) {
                    item(key = "first-steps-top") {
                        FirstStepsCard(
                            state = helpState,
                            collapsed = firstStepsCollapsed,
                            compactWhenCollapsed = false,
                            onToggle = onToggleFirstSteps,
                            onOpenStep = onOpenHelpStep,
                        )
                    }
                }

                item(key = "quick-actions") {
                    QuickActionsRow(
                        onOpenActivity = onOpenActivity,
                        onOpenReminders = onOpenReminders,
                    )
                }

                if (summary != null) {
                    item(key = "kpi-collection") {
                        CollectionHeroCard(summary, state.currencySymbol)
                    }
                    item(key = "kpi-occupancy") {
                        OccupancyCard(summary)
                    }
                } else if (!state.summaryLoading) {
                    item(key = "summary-empty") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.dashboard_summary_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                if (allStepsCompleted) {
                    item(key = "first-steps-completed") {
                        FirstStepsCard(
                            state = helpState,
                            collapsed = firstStepsCollapsed,
                            compactWhenCollapsed = true,
                            onToggle = onToggleFirstSteps,
                            onOpenStep = onOpenHelpStep,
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
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.dashboard_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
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
                            onRenew = { onRequestRenew(contract) },
                            onView = { onOpenContractTenant(contract) },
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
private fun QuickActionsRow(
    onOpenActivity: () -> Unit,
    onOpenReminders: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onOpenActivity,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_calendar),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.dashboard_activity_button),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onOpenReminders != null) {
            FilledTonalButton(
                onClick = onOpenReminders,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_whatsapp),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.dashboard_reminders_short),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun CollectionHeroCard(summary: DashboardSummary, currencySymbol: String) {
    val extended = DeptosExtendedTheme.colors
    val expected = MoneyFormat.parse(summary.month.expected)
    val collected = MoneyFormat.parse(summary.month.collected)
    val pending = MoneyFormat.parse(summary.month.pending)
    val progress = if (expected.signum() > 0) {
        collected.divide(expected, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(
                    R.string.dashboard_summary_month_title,
                    summary.period.year,
                    summary.period.month,
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.dashboard_month_collected_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = money(summary.month.collected, currencySymbol),
                    style = MaterialTheme.typography.headlineMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = extended.success,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                color = extended.success,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.dashboard_month_expected_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = money(summary.month.expected, currencySymbol),
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = stringResource(R.string.dashboard_month_pending_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = money(summary.month.pending, currencySymbol),
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        color = if (pending.signum() > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OccupancyCard(summary: DashboardSummary) {
    val total = summary.properties.total
    val occupied = summary.properties.occupied
    val parsedRate = summary.properties.occupancyRate
        .replace(',', '.')
        .trim()
        .toFloatOrNull()
    val progress = when {
        parsedRate != null -> (parsedRate / 100f).coerceIn(0f, 1f)
        total > 0 -> (occupied.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.dashboard_summary_properties_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricTile(
                    label = stringResource(R.string.dashboard_properties_total_label),
                    value = total.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = stringResource(R.string.dashboard_properties_occupied_label),
                    value = occupied.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = stringResource(R.string.dashboard_properties_vacant_label),
                    value = summary.properties.vacant.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.dashboard_occupancy_rate, summary.properties.occupancyRate),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TodoRow(todo: DashboardTodo) {
    val extended = DeptosExtendedTheme.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
                        todo.completed -> extended.success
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                debtor.tenantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    R.string.dashboard_debt_tenant,
                    money(debtor.totalDebt, currencySymbol),
                    debtor.monthsOwed,
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = FontWeight.Medium,
            )
            if (debtor.propertyNames.isNotEmpty()) {
                Text(
                    stringResource(R.string.dashboard_properties, debtor.propertyNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FirstStepsCard(
    state: HelpUiState,
    collapsed: Boolean,
    compactWhenCollapsed: Boolean,
    onToggle: () -> Unit,
    onOpenStep: (HelpStep) -> Unit,
) {
    val extended = DeptosExtendedTheme.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        val showCompactOneLine = collapsed && compactWhenCollapsed
        Column(
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = if (showCompactOneLine) 6.dp else 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCompactOneLine) {
                    Text(
                        text = "${stringResource(R.string.first_steps_title)} · ${
                            stringResource(
                                R.string.first_steps_progress,
                                state.completedCount,
                                state.totalCount,
                            )
                        }",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = extended.success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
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
                }
                TextButton(
                    onClick = onToggle,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (collapsed) {
                                R.string.first_steps_expand
                            } else {
                                R.string.first_steps_collapse
                            },
                        ),
                    )
                }
            }
            if (!showCompactOneLine) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    color = if (compactWhenCollapsed) extended.success else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
            }
            if (!collapsed) {
                state.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (step.completed) "✓" else "○",
                            color = if (step.completed) {
                                extended.success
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
                        TextButton(
                            onClick = { onOpenStep(step.step) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .widthIn(min = 48.dp),
                        ) {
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                contract.tenantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (contract.daysRemaining == 0) {
                    stringResource(R.string.dashboard_days_remaining_today)
                } else {
                    stringResource(R.string.dashboard_days_remaining, contract.daysRemaining)
                },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            contract.reference?.takeIf { it.isNotBlank() }?.let {
                Text(
                    stringResource(R.string.dashboard_reference, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.dashboard_end_date, formatDisplayDate(contract.endDate)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (contract.propertyNames.isNotEmpty()) {
                Text(
                    stringResource(R.string.dashboard_properties, contract.propertyNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canWrite && !contract.tenantLocalId.isNullOrBlank()) {
                    Button(
                        onClick = onRenew,
                        enabled = !renewing,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            stringResource(
                                if (renewing) R.string.dashboard_renewing else R.string.dashboard_renew,
                            ),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onView,
                    enabled = !renewing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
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
