package com.deptos.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateWarning

enum class DuplicateResourceKind {
    PROPERTY,
    TENANT,
    LEASE,
}

@Composable
fun DuplicateWarningBanner(
    warning: DuplicateWarning,
    resourceKind: DuplicateResourceKind,
    modifier: Modifier = Modifier,
) {
    DuplicateWarningBanner(
        message = duplicateWarningMessage(warning, resourceKind),
        modifier = modifier,
    )
}

@Composable
internal fun duplicateWarningMessage(
    warning: DuplicateWarning,
    resourceKind: DuplicateResourceKind,
): String {
    val match = warning.matches.firstOrNull()
    val matchName = match?.name?.trim().orEmpty()
    return when (resourceKind) {
        DuplicateResourceKind.PROPERTY -> {
            if (matchName.isNotEmpty()) {
                stringResource(R.string.duplicate_warning_property_name, matchName)
            } else {
                warning.message.takeIf { it.isNotBlank() } ?: stringResource(R.string.duplicate_warning_generic)
            }
        }
        DuplicateResourceKind.TENANT -> {
            val hasName = "name" in warning.fields
            val hasTaxId = "tax_id" in warning.fields
            val display = matchName.ifEmpty { match?.taxId?.trim().orEmpty() }
            when {
                display.isEmpty() ->
                    warning.message.takeIf { it.isNotBlank() } ?: stringResource(R.string.duplicate_warning_generic)
                hasName && hasTaxId ->
                    stringResource(R.string.duplicate_warning_tenant_name_and_tax_id, display)
                hasTaxId ->
                    stringResource(R.string.duplicate_warning_tenant_tax_id, display)
                else ->
                    stringResource(R.string.duplicate_warning_tenant_name, display)
            }
        }
        DuplicateResourceKind.LEASE -> {
            if (matchName.isNotEmpty()) {
                stringResource(R.string.duplicate_warning_lease_name, matchName)
            } else {
                warning.message.takeIf { it.isNotBlank() } ?: stringResource(R.string.duplicate_warning_generic)
            }
        }
    }
}

@Composable
fun DuplicateWarningBanner(message: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(imageVector = Icons.Outlined.Info, contentDescription = null)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.duplicate_warning_title),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun DeleteCheckDialog(
    title: String,
    intro: String,
    confirmLabel: String,
    cancelLabel: String,
    check: DeleteCheck?,
    loading: Boolean,
    failure: Throwable?,
    blockedFallback: String,
    unverifiedMessage: String,
    countLabels: Map<String, Int>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = intro, style = MaterialTheme.typography.bodyMedium)
                when {
                    loading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.delete_check_checking),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    check != null -> {
                        if (check.blocked) {
                            Text(
                                text = check.reason?.takeIf { it.isNotBlank() } ?: blockedFallback,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        check.counts.forEach { (key, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = countLabel(key, countLabels),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = value.toString(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    failure != null -> Text(
                        text = unverifiedMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !loading && check?.blocked != true,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel)
            }
        },
    )
}

@Composable
private fun countLabel(key: String, labels: Map<String, Int>): String {
    val resource = labels[key] ?: return key
    return stringResource(resource)
}
