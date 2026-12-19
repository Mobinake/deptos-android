package com.deptos.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.deptos.android.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val ISO_DATE_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val DISPLAY_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val DISPLAY_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

fun formatDisplayDate(raw: String): String {
    val parsed = parseIsoDateValue(raw) ?: return raw
    return parsed.format(DISPLAY_DATE_FORMATTER)
}

fun formatDisplayDateTime(
    isoTimestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val trimmed = isoTimestamp.trim()
    if (trimmed.isEmpty()) return isoTimestamp
    val zoned = runCatching { OffsetDateTime.parse(trimmed).toInstant().atZone(zoneId) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(trimmed).atZone(zoneId) }.getOrNull()
        ?: return isoTimestamp
    return zoned.format(DISPLAY_DATE_TIME_FORMATTER)
}

fun parseIsoDateValue(raw: String): LocalDate? {
    val trimmed = raw.trim()
    if (!ISO_DATE_PATTERN.matches(trimmed)) return null
    return runCatching { LocalDate.parse(trimmed) }.getOrNull()
}

fun isoDateToPickerMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun pickerMillisToDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerField(
    value: String,
    label: String,
    enabled: Boolean = true,
    clearable: Boolean = false,
    error: String? = null,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    var pickerVisible by rememberSaveable { mutableStateOf(false) }
    val formattedValue = formatDisplayDate(value)
    val pickerDescription = if (formattedValue.isBlank()) {
        label
    } else {
        "$label: $formattedValue"
    }
    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = formattedValue,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { Icon(Icons.Outlined.DateRange, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .semantics {
                    role = Role.Button
                    contentDescription = pickerDescription
                }
                .clickable(enabled = enabled, role = Role.Button) { pickerVisible = true },
        )
    }
    if (pickerVisible) {
        val initialDate = parseIsoDateValue(value) ?: LocalDate.now()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = isoDateToPickerMillis(initialDate),
        )
        DatePickerDialog(
            onDismissRequest = { pickerVisible = false },
            confirmButton = {
                TextButton(
                    enabled = pickerState.selectedDateMillis != null,
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            onChange(pickerMillisToDate(millis).toString())
                        }
                        pickerVisible = false
                    },
                ) {
                    Text(stringResource(R.string.date_picker_accept))
                }
            },
            dismissButton = {
                Row {
                    if (clearable && value.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onChange("")
                                pickerVisible = false
                            },
                        ) {
                            Text(stringResource(R.string.date_picker_clear))
                        }
                    }
                    TextButton(onClick = { pickerVisible = false }) {
                        Text(stringResource(R.string.date_picker_cancel))
                    }
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}
