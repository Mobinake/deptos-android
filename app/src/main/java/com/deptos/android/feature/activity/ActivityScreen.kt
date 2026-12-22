package com.deptos.android.feature.activity

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.export.CsvExportFiles
import com.deptos.android.domain.model.ActivityTenant
import com.deptos.android.domain.model.CsvReport
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular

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
    ActivityContent(
        state = state,
        exportState = exportState,
        onPreviousYear = viewModel::previousYear,
        onNextYear = viewModel::nextYear,
        onRefresh = viewModel::refresh,
        onClearError = viewModel::clearError,
        onExport = { report -> exportViewModel.export(report, state.year) },
        onClearExportError = exportViewModel::clearError,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityContent(
    state: ActivityUiState,
    exportState: CsvExportUiState,
    onPreviousYear: () -> Unit,
    onNextYear: () -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onExport: (CsvReport) -> Unit,
    onClearExportError: () -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "year-stepper") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onPreviousYear,
                            enabled = state.year > ActivityViewModel.MIN_YEAR,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.activity_prev_year),
                            )
                        }
                        Text(
                            text = state.year.toString(),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onNextYear,
                            enabled = state.year < ActivityViewModel.MAX_YEAR,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.activity_next_year),
                            )
                        }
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
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onClearError,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.activity_cancel))
                            }
                        }
                    }
                }
            }

            item(key = "export") {
                ExportCard(
                    year = state.year,
                    state = exportState,
                    onExport = onExport,
                    onClearError = onClearExportError,
                )
            }

            val activity = state.activity
            when {
                state.loading && activity == null -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                activity == null || activity.tenants.isEmpty() -> {
                    item(key = "empty") {
                        EmptyStateCard(
                            title = stringResource(R.string.activity_empty_title),
                            description = stringResource(R.string.activity_empty),
                            iconRes = R.drawable.ic_calendar,
                        )
                    }
                }

                else -> {
                    items(activity.tenants, key = { "activity-${it.tenantId}" }) { tenant ->
                        ActivityTenantCard(tenant)
                    }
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
    var expanded by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded }
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.activity_export_title, year),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Filled.KeyboardArrowUp
                        } else {
                            Icons.Filled.KeyboardArrowDown
                        },
                        contentDescription = stringResource(
                            if (expanded) R.string.activity_export_collapse else R.string.activity_export_expand,
                        ),
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CsvReport.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { report ->
                                val exporting = state.exporting == report
                                OutlinedButton(
                                    onClick = { onExport(report) },
                                    enabled = state.exporting == null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                ) {
                                    if (exporting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = if (exporting) {
                                            stringResource(R.string.activity_export_downloading)
                                        } else {
                                            stringResource(report.labelRes())
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            state.error?.let { error ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearError,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.activity_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityTenantCard(tenant: ActivityTenant) {
    val extended = DeptosExtendedTheme.colors
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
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
                text = tenant.tenantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            tenant.reference?.takeIf { it.isNotBlank() }?.let { reference ->
                Text(
                    text = stringResource(R.string.activity_tenant_reference, reference),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp),
            ) {
                ActivityCell(
                    text = stringResource(R.string.activity_month_header),
                    weight = 0.6f,
                    bold = true,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_total_header),
                    weight = 1.4f,
                    bold = true,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_paid_header),
                    weight = 1.4f,
                    bold = true,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ActivityCell(
                    text = stringResource(R.string.activity_balance_header),
                    weight = 1.4f,
                    bold = true,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            tenant.months.sortedBy { it.month }.forEach { month ->
                val totalAmount = MoneyFormat.parse(month.total)
                val paidAmount = MoneyFormat.parse(month.paid)
                val balanceAmount = MoneyFormat.parse(month.balance)
                val isZeroActivity = totalAmount.signum() == 0 &&
                    paidAmount.signum() == 0 &&
                    balanceAmount.signum() == 0
                val isFullyPaid = balanceAmount.signum() == 0 && paidAmount.signum() > 0
                val hasBalance = balanceAmount.signum() > 0

                val rowBaseColor = if (isZeroActivity) mutedColor else MaterialTheme.colorScheme.onSurface
                val paidColor = when {
                    isZeroActivity -> mutedColor
                    isFullyPaid -> extended.success
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val balanceColor = when {
                    isZeroActivity -> mutedColor
                    hasBalance -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.dp),
                ) {
                    ActivityCell(
                        text = month.month.toString(),
                        weight = 0.6f,
                        color = rowBaseColor,
                    )
                    ActivityCell(
                        text = money(month.total),
                        weight = 1.4f,
                        color = rowBaseColor,
                    )
                    ActivityCell(
                        text = money(month.paid),
                        weight = 1.4f,
                        color = paidColor,
                        bold = isFullyPaid,
                    )
                    ActivityCell(
                        text = money(month.balance),
                        weight = 1.4f,
                        color = balanceColor,
                        bold = hasBalance,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.ActivityCell(
    text: String,
    weight: Float,
    color: Color = MaterialTheme.colorScheme.onSurface,
    bold: Boolean = false,
) {
    Text(
        text = text,
        style = (if (bold) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall).tabular(),
        fontWeight = if (bold) FontWeight.SemiBold else null,
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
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
