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
import com.deptos.android.feature.help.HelpStep
import com.deptos.android.feature.help.HelpUiState
import com.deptos.android.feature.help.HelpViewModel
import com.deptos.android.ui.messageText

@Composable
fun DashboardScreen(
    onOpenTenant: (String?) -> Unit,
    onOpenHelpStep: (HelpStep) -> Unit = {},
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.dashboard_section_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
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
        if (state.loading) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(16.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        } else if (state.contracts.isEmpty()) {
            Text(
                text = stringResource(R.string.dashboard_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.contracts, key = { "${it.tenantServerId ?: it.tenantLocalId}-${it.endDate}" }) { contract ->
                    ContractCard(
                        contract = contract,
                        canWrite = state.canWrite,
                        renewing = state.renewing,
                        onRenew = { viewModel.requestRenew(contract) },
                        onView = { viewModel.openTenant(contract) },
                    )
                }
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
                stringResource(R.string.dashboard_end_date, contract.endDate),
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
