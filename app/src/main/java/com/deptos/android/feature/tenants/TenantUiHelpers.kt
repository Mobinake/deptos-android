package com.deptos.android.feature.tenants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.ui.ContactAction
import com.deptos.android.ui.ContactActionsRow
import com.deptos.android.ui.label
import com.deptos.android.ui.theme.DeptosExtendedTheme
import com.deptos.android.ui.theme.tabular

@Composable
internal fun tenantSortLabel(order: TenantSortOrder): String = stringResource(
    when (order) {
        TenantSortOrder.NAME_ASC -> R.string.sort_name_asc
        TenantSortOrder.NAME_DESC -> R.string.sort_name_desc
        TenantSortOrder.END_DATE_ASC -> R.string.sort_end_date_asc
    },
)

@Composable
internal fun propertyName(propertyId: Int, properties: List<Property>): String =
    properties.firstOrNull { it.serverId == propertyId }?.name
        ?: stringResource(R.string.tenant_property_label, propertyId)

internal data class TenantDropdownOption(
    val id: String,
    val label: String,
    val supporting: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TenantDropdownField(
    label: String,
    selectedId: String,
    selectedFallback: String,
    options: List<TenantDropdownOption>,
    enabled: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.id == selectedId }
    val displayValue = selected?.let { option ->
        listOfNotNull(option.label, option.supporting).joinToString(" · ")
    } ?: selectedFallback
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = displayValue,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(option.label)
                            option.supporting?.let { supporting ->
                                Text(
                                    text = supporting,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.id)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
internal fun TenantStatusPill(
    status: TenantStatus,
    modifier: Modifier = Modifier,
) {
    val extended = DeptosExtendedTheme.colors
    val containerColor = if (status == TenantStatus.ACTIVE) {
        extended.successContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (status == TenantStatus.ACTIVE) {
        extended.onSuccessContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = status.label(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun TenantSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun TenantMutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun TenantErrorText(text: String) {
    Text(text = text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun TenantDetailRow(
    label: String,
    value: String,
    actions: List<ContactAction> = emptyList(),
    tabular: Boolean = false,
) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (tabular) {
                MaterialTheme.typography.bodyMedium.tabular()
            } else {
                MaterialTheme.typography.bodyMedium
            },
        )
        ContactActionsRow(actions = actions, value = value)
    }
}

@Composable
internal fun TenantMetricRow(
    label: String,
    value: String,
    bold: Boolean = false,
    accent: Boolean = false,
) {
    if (value.isBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = (if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium).tabular(),
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
internal fun TenantField(
    value: String,
    label: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    helperText: String? = null,
    error: String? = null,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: helperText)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = { focusManager.moveFocus(FocusDirection.Next) },
            onDone = { focusManager.clearFocus() },
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
