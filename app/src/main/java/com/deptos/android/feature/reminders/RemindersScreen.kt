package com.deptos.android.feature.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.core.share.WhatsAppShare
import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.ui.LocalAppSnackbar
import com.deptos.android.ui.formatDisplayDate
import com.deptos.android.ui.formatDisplayDateTime
import com.deptos.android.ui.messageText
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DaysField(
                value = state.unpaidDaysInput,
                label = stringResource(R.string.reminders_unpaid_days),
                enabled = !state.refreshing,
                onChange = viewModel::updateUnpaidDays,
                modifier = Modifier.weight(1f),
            )
            DaysField(
                value = state.contractDaysInput,
                label = stringResource(R.string.reminders_contract_days),
                enabled = !state.refreshing,
                onChange = viewModel::updateContractDays,
                modifier = Modifier.weight(1f),
            )
            DaysField(
                value = state.documentDaysInput,
                label = stringResource(R.string.reminders_document_days),
                enabled = !state.refreshing,
                onChange = viewModel::updateDocumentDays,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = viewModel::applyThresholds,
                enabled = !state.refreshing,
            ) {
                Text(stringResource(R.string.reminders_apply))
            }
            OutlinedButton(
                onClick = viewModel::refresh,
                enabled = !state.refreshing,
            ) {
                Text(
                    stringResource(
                        if (state.refreshing) R.string.reminders_refreshing else R.string.reminders_refresh,
                    ),
                )
            }
        }
        if (state.thresholdsError) {
            Text(
                text = stringResource(R.string.reminders_invalid_thresholds),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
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
                TextButton(onClick = viewModel::refresh) {
                    Text(stringResource(R.string.reminders_error_retry))
                }
            }
        }
        state.generatedAt?.takeIf { it.isNotBlank() }?.let { generatedAt ->
            Text(
                text = stringResource(R.string.reminders_generated_at, formatDisplayDateTime(generatedAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            state.loading -> {
                val loadingDescription = stringResource(R.string.loading_content_description)
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics { contentDescription = loadingDescription },
                )
            }
            state.isEmpty -> {
                Text(
                    text = stringResource(R.string.reminders_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.reminders, key = { it.tenantId }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            onOpenWhatsapp = { url ->
                                if (!WhatsAppShare.open(context, url)) {
                                    scope.launch { snackbar?.showSnackbar(whatsappUnavailable) }
                                }
                            },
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
        label = { Text(label) },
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = reminder.tenantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            reminder.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                Text(
                    text = stringResource(R.string.reminders_phone, phone),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (reminder.totalDebt.toBigDecimalOrNull()?.signum() != 0) {
                Text(
                    text = stringResource(R.string.reminders_total_debt, money(reminder.totalDebt)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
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
                    style = MaterialTheme.typography.bodySmall,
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
            SectionLabel(stringResource(R.string.reminders_message_preview))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = reminder.message,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                )
            }
            val url = reminder.whatsappUrl
            if (url != null) {
                Button(
                    onClick = { onOpenWhatsapp(url) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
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
                    modifier = Modifier.fillMaxWidth(),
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
        style = MaterialTheme.typography.bodySmall,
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
