package com.deptos.android.feature.rents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deptos.android.R
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.label
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import java.math.BigDecimal
import kotlin.math.roundToInt
import java.math.RoundingMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RentsListScreen(
    state: RentsUiState,
    onQueryChange: (String) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectPeriod: (Int, Int) -> Unit,
    onStatusChange: (RentStatus?) -> Unit,
    onBuildingChange: (Int?) -> Unit,
    onClearFilters: () -> Unit,
    onClearTenantFilter: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDetail: (Int, Long) -> Unit,
    onQuickCharge: (Int, Long, BigDecimal) -> Unit,
    onClearError: () -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var buildingsExpanded by rememberSaveable { mutableStateOf(false) }
    val showBuildingToggle = state.buildings.size > 1 || state.buildingFilterId != null
    val activeBuildingName = state.buildings
        .firstOrNull { it.serverId == state.buildingFilterId }
        ?.name

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.tenantIdFilter != null) {
                val bannerTenantName = state.rents
                    .firstOrNull { it.tenantId == state.tenantIdFilter }
                    ?.tenantName
                val bannerText = bannerTenantName?.let {
                    stringResource(R.string.rents_tenant_history_banner, it)
                } ?: stringResource(R.string.rents_tenant_history_banner_fallback)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onClearTenantFilter,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.rents_view_monthly))
                        }
                    }
                }
            } else {
                PeriodSelectorRow(
                    year = state.year,
                    month = state.month,
                    onPrevious = onPreviousMonth,
                    onNext = onNextMonth,
                    onPickPeriod = { pickerOpen = true },
                )
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.rents_search)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = if (state.query.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { onQueryChange("") },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.properties_clear_filters),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showBuildingToggle) {
                        FilterChip(
                            selected = state.buildingFilterId != null || buildingsExpanded,
                            onClick = { buildingsExpanded = !buildingsExpanded },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_filter),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = activeBuildingName
                                        ?: stringResource(R.string.rents_building_filter_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                    FilterChip(
                        selected = state.statusFilter == null,
                        onClick = { onStatusChange(null) },
                        label = { Text(stringResource(R.string.rents_filter_all), maxLines = 1) },
                    )
                    RentStatus.entries.forEach { status ->
                        FilterChip(
                            selected = state.statusFilter == status,
                            onClick = { onStatusChange(status) },
                            label = { Text(status.label(), maxLines = 1) },
                        )
                    }
                }
                AnimatedVisibility(visible = showBuildingToggle && buildingsExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.buildingFilterId == null,
                            onClick = { onBuildingChange(null) },
                            label = { Text(stringResource(R.string.properties_building_all), maxLines = 1) },
                        )
                        state.buildings.forEach { building ->
                            val buildingId = building.serverId ?: return@forEach
                            FilterChip(
                                selected = state.buildingFilterId == buildingId,
                                onClick = { onBuildingChange(buildingId) },
                                label = { Text(building.name, maxLines = 1) },
                            )
                        }
                    }
                }
            }

            if (!state.isOnline) {
                OfflineNoticeBanner(stringResource(R.string.rents_offline_banner))
            }

            RentMonthTotalsCard(
                totals = state.totals,
                currencySymbol = state.currencySymbol,
            )

            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error.messageText(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = onClearError,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.rent_cancel))
                    }
                }
            }

            if (state.loading) {
                val loadingDescription = stringResource(R.string.loading_content_description)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.semantics { contentDescription = loadingDescription },
                    )
                }
            } else if (state.rents.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    item(key = "empty") {
                        EmptyStateCard(
                            title = stringResource(R.string.rents_empty_title),
                            description = stringResource(R.string.rents_empty),
                            iconRes = R.drawable.ic_payments,
                            actionLabel = if (state.hasActiveFilters) {
                                stringResource(R.string.properties_clear_filters)
                            } else {
                                null
                            },
                            onAction = if (state.hasActiveFilters) onClearFilters else null,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.rents, key = { it.id }) { rent ->
                        RentSummaryCard(
                            rent = rent,
                            currencySymbol = state.currencySymbol,
                            canWrite = state.canWrite,
                            isOnline = state.isOnline,
                            onClick = { onOpenDetail(rent.tenantId, rent.term) },
                            onQuickCharge = { onQuickCharge(rent.tenantId, rent.term, rent.remaining) },
                        )
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        PeriodPickerSheet(
            initialYear = state.year,
            initialMonth = state.month,
            onDismiss = { pickerOpen = false },
            onConfirm = { y, m ->
                pickerOpen = false
                onSelectPeriod(y, m)
            },
        )
    }
}

@Composable
internal fun PeriodSelectorRow(
    year: Int,
    month: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickPeriod: () -> Unit,
) {
    val label = String.format(Locale.US, "%04d/%02d", year, month)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        IconButton(
            onClick = onPrevious,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.rents_prev_month),
            )
        }
        Surface(
            onClick = onPickPeriod,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_calendar),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        IconButton(
            onClick = onNext,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.rents_next_month),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PeriodPickerSheet(
    initialYear: Int,
    initialMonth: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedYear by rememberSaveable { mutableIntStateOf(initialYear) }
    var selectedMonth by rememberSaveable { mutableIntStateOf(initialMonth) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.rents_period_picker_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (selectedYear > 1970) selectedYear -= 1 },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.rents_period_prev_year),
                    )
                }
                Text(
                    text = selectedYear.toString(),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                IconButton(
                    onClick = { if (selectedYear < 2100) selectedYear += 1 },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.rents_period_next_year),
                    )
                }
            }
            for (rowIndex in 0..2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (colIndex in 1..4) {
                        val monthValue = rowIndex * 4 + colIndex
                        FilterChip(
                            selected = selectedMonth == monthValue,
                            onClick = { selectedMonth = monthValue },
                            label = {
                                Text(
                                    text = shortMonthLabel(monthValue),
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = { onConfirm(selectedYear, selectedMonth) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.rents_period_apply))
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.rent_cancel))
            }
        }
    }
}

@Composable
internal fun RentMonthTotalsCard(
    totals: RentMonthTotals,
    currencySymbol: String,
) {
    val extended = DeptosExtendedTheme.colors
    val hasCredit = totals.remaining < BigDecimal.ZERO
    val rawRatio = if (totals.grandTotal > BigDecimal.ZERO) {
        totals.payment
            .divide(totals.grandTotal, 4, RoundingMode.HALF_UP)
            .toFloat()
    } else {
        0f
    }
    val progress = rawRatio.coerceIn(0f, 1f)
    val progressPercent = (progress * 100f).roundToInt()
    val progressColor = if (progress >= 1f && totals.grandTotal > BigDecimal.ZERO) {
        extended.success
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rents_summary_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.rents_collection_percent, progressPercent),
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = progressColor,
                    maxLines = 1,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                color = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TotalMetric(
                    label = stringResource(R.string.rents_summary_total),
                    value = MoneyFormat.format(totals.grandTotal, currencySymbol),
                    modifier = Modifier.weight(1f),
                )
                TotalMetric(
                    label = stringResource(R.string.rents_summary_paid),
                    value = MoneyFormat.format(totals.payment, currencySymbol),
                    valueColor = if (totals.payment > BigDecimal.ZERO) {
                        extended.success
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f),
                )
                TotalMetric(
                    label = stringResource(
                        if (hasCredit) R.string.rents_summary_credit else R.string.rents_summary_remaining,
                    ),
                    value = MoneyFormat.format(
                        if (hasCredit) totals.remaining.abs() else totals.remaining,
                        currencySymbol,
                    ),
                    labelColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    valueColor = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(
                    R.string.rents_summary_counts,
                    totals.count,
                    totals.paidCount,
                    totals.partiallyPaidCount,
                    totals.unpaidCount,
                    totals.notDueCount,
                ),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun TotalMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.tabular().copy(letterSpacing = (-0.2).sp),
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun RentSummaryCard(
    rent: RentSummary,
    currencySymbol: String,
    canWrite: Boolean,
    isOnline: Boolean,
    onClick: () -> Unit,
    onQuickCharge: () -> Unit,
) {
    val extended = DeptosExtendedTheme.colors
    val hasCredit = rent.remaining < BigDecimal.ZERO
    val hasRemaining = rent.remaining > BigDecimal.ZERO

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rent.tenantName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                RentStatusBadge(rent.status)
            }
            if (rent.propertyNames.isNotEmpty()) {
                Text(
                    text = rent.propertyNames.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(
                    R.string.rents_period_range,
                    formatDisplayDate(rent.periodStart),
                    formatDisplayDate(rent.periodEnd),
                ) + " · " + stringResource(R.string.rents_due_date, formatDisplayDate(rent.dueDate)),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${stringResource(R.string.rents_summary_total)}: ${MoneyFormat.format(rent.grandTotal, currencySymbol)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${stringResource(R.string.rents_summary_paid)}: ${MoneyFormat.format(rent.payment, currencySymbol)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (hasCredit) R.string.rents_summary_credit else R.string.rents_summary_remaining,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasCredit) extended.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        text = MoneyFormat.format(
                            if (hasCredit) rent.remaining.abs() else rent.remaining,
                            currencySymbol,
                        ),
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            hasCredit -> extended.success
                            hasRemaining -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
            if (canWrite && hasRemaining) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isOnline) {
                        Text(
                            text = stringResource(R.string.offline_control_requires_connection),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    FilledTonalButton(
                        onClick = onQuickCharge,
                        enabled = isOnline,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_payments),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.rents_quick_charge))
                    }
                }
            } else if (!hasRemaining) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = extended.success,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                if (hasCredit) R.string.rents_summary_credit else R.string.rent_status_paid,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = extended.success,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = stringResource(R.string.rents_view_detail),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
