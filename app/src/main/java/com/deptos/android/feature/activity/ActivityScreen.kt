package com.deptos.android.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.export.CsvExportFiles
import com.deptos.android.domain.model.ActivityTenant
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.ui.messageText

@Composable
fun ActivityScreen(
    viewModel: ActivityViewModel = hiltViewModel(),
    exportViewModel: CsvExportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val exportState by exportViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(exportState.lastExported) {
        val exported = exportState.lastExported ?: return@LaunchedEffect
        val shared = CsvExportFiles.share(context, exported.file)
        exportViewModel.onShared(shared)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = viewModel::previousYear,
                enabled = state.year > ActivityViewModel.MIN_YEAR,
            ) {
                Text(stringResource(R.string.activity_prev_year))
            }
            Text(
                text = stringResource(R.string.activity_year, state.year),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = viewModel::nextYear,
                enabled = state.year < ActivityViewModel.MAX_YEAR,
            ) {
                Text(stringResource(R.string.activity_next_year))
            }
        }
        Button(
            onClick = viewModel::refresh,
            enabled = !state.refreshing,
        ) {
            Text(
                stringResource(
                    if (state.refreshing) R.string.activity_refreshing else R.string.activity_refresh,
                ),
            )
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::clearError) {
                    Text(stringResource(R.string.activity_cancel))
                }
            }
        }
        ExportCard(
            year = state.year,
            state = exportState,
            onExport = { report -> exportViewModel.export(report, state.year) },
            onClearError = exportViewModel::clearError,
        )
        val activity = state.activity
        if (state.loading && activity == null) {
            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
        } else if (activity == null || activity.tenants.isEmpty()) {
            Text(
                text = stringResource(R.string.activity_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(activity.tenants, key = { "activity-${it.tenantId}" }) { tenant ->
                    ActivityTenantCard(tenant)
                }
            }
        }
    }
}

@Composable
private fun ExportCard(
    year: Int,
    state: CsvExportUiState,
    onExport: (CsvReport) -> Unit,
    onClearError: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.activity_export_title, year),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            CsvReport.entries.forEach { report ->
                val exporting = state.exporting == report
                OutlinedButton(
                    onClick = { onExport(report) },
                    enabled = state.exporting == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    Text(
                        text = if (exporting) {
                            stringResource(R.string.activity_export_downloading)
                        } else {
                            stringResource(report.labelRes())
                        },
                        modifier = Modifier.padding(start = if (exporting) 8.dp else 0.dp),
                    )
                }
            }
            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearError) {
                        Text(stringResource(R.string.activity_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityTenantCard(tenant: ActivityTenant) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = tenant.tenantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            tenant.reference?.takeIf { it.isNotBlank() }?.let { reference ->
                Text(
                    text = stringResource(R.string.activity_tenant_reference, reference),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                ActivityCell(
                    text = stringResource(R.string.activity_month_header),
                    weight = 0.8f,
                    bold = true,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_total_header),
                    weight = 1.4f,
                    bold = true,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_paid_header),
                    weight = 1.4f,
                    bold = true,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_balance_header),
                    weight = 1.4f,
                    bold = true,
                )
            }
            tenant.months.sortedBy { it.month }.forEach { month ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    ActivityCell(text = month.month.toString(), weight = 0.8f)
                    ActivityCell(text = money(month.total), weight = 1.4f)
                    ActivityCell(text = money(month.paid), weight = 1.4f)
                    ActivityCell(text = money(month.balance), weight = 1.4f)
                }
            }
        }
    }
}

@Composable
private fun RowScope.ActivityCell(
    text: String,
    weight: Float,
    bold: Boolean = false,
) {
    Text(
        text = text,
        style = if (bold) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
        fontWeight = if (bold) FontWeight.SemiBold else null,
        textAlign = TextAlign.End,
        modifier = Modifier.weight(weight),
    )
}

@Composable
private fun CsvReport.labelRes(): Int = when (this) {
    CsvReport.TENANTS_INCOMING -> R.string.activity_export_tenants_incoming
    CsvReport.TENANTS_OUTGOING -> R.string.activity_export_tenants_outgoing
    CsvReport.SETTLEMENTS -> R.string.activity_export_settlements
    CsvReport.ACCOUNTING -> R.string.activity_export_accounting
}

private fun money(raw: String): String = MoneyFormat.format(MoneyFormat.parse(raw))
