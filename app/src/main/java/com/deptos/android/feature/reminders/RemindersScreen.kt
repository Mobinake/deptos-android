package com.deptos.android.feature.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.share.WhatsAppShare
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.formatDisplayDateTime
import com.deptos.android.ui.messageText
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
fun RemindersScreen(
    onOpenTenant: ((Int) -> Unit)? = null,
    viewModel: RemindersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val whatsappUnavailable = stringResource(R.string.whatsapp_unavailable)

    RemindersContent(
        state = state,
        onUnpaidDaysChange = viewModel::updateUnpaidDays,
        onContractDaysChange = viewModel::updateContractDays,
        onDocumentDaysChange = viewModel::updateDocumentDays,
        onApplyThresholds = viewModel::applyThresholds,
        onRefresh = viewModel::refresh,
        onOpenWhatsapp = { url ->
            if (!WhatsAppShare.open(context, url)) {
                scope.launch { snackbar?.showSnackbar(whatsappUnavailable) }
            }
        },
        onOpenTenant = onOpenTenant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemindersContent(
    state: RemindersUiState,
    onUnpaidDaysChange: (String) -> Unit,
    onContractDaysChange: (String) -> Unit,
    onDocumentDaysChange: (String) -> Unit,
    onApplyThresholds: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWhatsapp: (String) -> Unit,
    onOpenTenant: ((Int) -> Unit)?,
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
            item(key = "thresholds") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_thresholds_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DaysField(
                                value = state.unpaidDaysInput,
                                label = stringResource(R.string.reminders_unpaid_short),
                                enabled = !state.refreshing,
                                onChange = onUnpaidDaysChange,
                                modifier = Modifier.weight(1f),
                            )
                            DaysField(
                                value = state.contractDaysInput,
                                label = stringResource(R.string.reminders_contract_short),
                                enabled = !state.refreshing,
                                onChange = onContractDaysChange,
                                modifier = Modifier.weight(1f),
                            )
                            DaysField(
                                value = state.documentDaysInput,
                                label = stringResource(R.string.reminders_document_short),
                                enabled = !state.refreshing,
                                onChange = onDocumentDaysChange,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (state.thresholdsError) {
                                Text(
                                    text = stringResource(R.string.reminders_invalid_thresholds),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Button(
                                onClick = onApplyThresholds,
                                enabled = !state.refreshing,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.reminders_apply))
                            }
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
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.reminders_error_retry))
                            }
                        }
                    }
                }
            }

            state.generatedAt?.takeIf { it.isNotBlank() }?.let { generatedAt ->
                item(key = "generated-at") {
                    Text(
                        text = stringResource(
                            R.string.reminders_generated_at,
                            formatDisplayDateTime(generatedAt),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when {
                state.loading -> {
                    item(key = "loading") {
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
                    }
                }

                state.isEmpty -> {
                    item(key = "empty") {
                        EmptyStateCard(
                            title = stringResource(R.string.reminders_empty_title),
                            description = stringResource(R.string.reminders_empty),
                            iconRes = R.drawable.ic_whatsapp,
                        )
                    }
                }

                else -> {
                    items(state.reminders, key = { it.tenantId }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            onOpenWhatsapp = onOpenWhatsapp,
                            onOpenTenant = onOpenTenant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DaysField(
    value: String,
    label: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun ReminderCard(
    reminder: TenantReminder,
    onOpenWhatsapp: (String) -> Unit,
    onOpenTenant: ((Int) -> Unit)?,
) {
    val extended = DeptosExtendedTheme.colors
    val hasDebt = (reminder.totalDebt.toBigDecimalOrNull()?.signum() ?: 0) != 0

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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = reminder.tenantName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    reminder.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                        Text(
                            text = stringResource(R.string.reminders_phone, phone),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (hasDebt) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminders_total_debt, money(reminder.totalDebt)),
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (reminder.unpaidRents.isNotEmpty()) {
                SectionLabel(stringResource(R.string.reminders_section_rents))
                reminder.unpaidRents.forEach { rent -> RentLine(rent) }
            }
            reminder.contract?.let { contract ->
                SectionLabel(stringResource(R.string.reminders_section_contract))
                Text(
                    text = stringResource(
                        R.string.reminders_contract_line,
                        formatDisplayDate(contract.endDate),
                        contract.daysRemaining,
                    ),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                )
            }
            if (reminder.documents.isNotEmpty()) {
                SectionLabel(stringResource(R.string.reminders_section_documents))
                reminder.documents.forEach { document ->
                    val expiryDays = document.daysUntilExpiry
                    val line = when {
                        document.expired && expiryDays != null -> stringResource(
                            R.string.reminders_document_expired,
                            document.name,
                            abs(expiryDays),
                        )
                        expiryDays != null -> stringResource(
                            R.string.reminders_document_expiring,
                            document.name,
                            expiryDays,
                        )
                        else -> document.name
                    }
                    Text(text = line, style = MaterialTheme.typography.bodySmall)
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_whatsapp),
                            contentDescription = null,
                            tint = extended.success,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.reminders_message_preview),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = reminder.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            val url = reminder.whatsappUrl
            if (url != null) {
                Button(
                    onClick = { onOpenWhatsapp(url) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_whatsapp),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.reminders_open_whatsapp))
                }
            } else {
                Text(
                    text = stringResource(R.string.reminders_no_phone),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (onOpenTenant != null) {
                OutlinedButton(
                    onClick = { onOpenTenant(reminder.tenantId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.reminders_open_tenant))
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun RentLine(rent: UnpaidRentReminder) {
    val statusLabel = stringResource(
        when (rent.status) {
            ReminderRentStatus.UNPAID -> R.string.reminders_rent_unpaid
            ReminderRentStatus.PARTIALLY_PAID -> R.string.reminders_rent_partially_paid
        },
    )
    Text(
        text = stringResource(
            R.string.reminders_rent_line,
            periodLabel(rent.periodStart),
            formatDisplayDate(rent.dueDate),
            rent.daysOverdue,
            money(rent.amount),
            statusLabel,
        ),
        style = MaterialTheme.typography.bodySmall.tabular(),
    )
}

private fun periodLabel(periodStart: String): String {
    val parts = periodStart.split("-")
    return if (parts.size >= 2 && parts[0].length == 4 && parts[1].length == 2) {
        "${parts[1]}/${parts[0]}"
    } else {
        periodStart
    }
}

private fun money(raw: String): String = MoneyFormat.format(MoneyFormat.parse(raw))
