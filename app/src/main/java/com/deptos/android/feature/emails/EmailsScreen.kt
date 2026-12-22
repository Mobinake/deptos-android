package com.deptos.android.feature.emails

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.deptos.android.domain.model.EmailKind
import com.deptos.android.domain.model.EmailLog
import com.deptos.android.domain.model.EmailStatus
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.messageText

@Composable
fun EmailsScreen(
    tenantId: Int? = null,
    tenantName: String? = null,
    viewModel: EmailsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(tenantId, tenantName) {
        viewModel.setTenant(tenantId, tenantName)
    }

    val titleTenant = state.tenantName
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (titleTenant != null) {
                Text(
                    text = stringResource(R.string.emails_title_tenant, titleTenant),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(modifier = Modifier.weight(1f)) {}
            }
            IconButton(
                onClick = viewModel::refresh,
                enabled = !state.refreshing,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.documents_refresh),
                )
            }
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
                    Text(stringResource(R.string.documents_dismiss))
                }
            }
        }
        if (state.loading || state.refreshing) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(8.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        }
        if (state.emails.isEmpty() && !state.loading) {
            EmptyStateCard(
                title = stringResource(R.string.emails_empty_title),
                description = stringResource(R.string.emails_empty),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.emails, key = { it.id }) { log ->
                    EmailCard(log)
                }
            }
        }
    }
}

@Composable
private fun EmailCard(log: EmailLog) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = log.subject, fontWeight = FontWeight.SemiBold)
            Text(
                text = "${log.toEmail} · ${emailKindLabel(log.kind)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "${emailStatusLabel(log.status)} · ${log.sentAt ?: log.createdAt}",
                style = MaterialTheme.typography.bodySmall,
                color = if (log.status == EmailStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            log.error?.takeIf { it.isNotBlank() }?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun emailKindLabel(kind: EmailKind): String = stringResource(
    when (kind) {
        EmailKind.RENT_NOTICE -> R.string.emails_kind_rent_notice
        EmailKind.RECEIPT -> R.string.emails_kind_receipt
        EmailKind.TEST -> R.string.emails_kind_test
    },
)

@Composable
private fun emailStatusLabel(status: EmailStatus): String = stringResource(
    when (status) {
        EmailStatus.SENT -> R.string.emails_status_sent
        EmailStatus.FAILED -> R.string.emails_status_failed
    },
)
