package com.deptos.android.ui.theme

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.OfflineNoticeBanner
import com.deptos.android.ui.SyncStatusBadge

@Composable
private fun DesignSystemShowcase() {
    val scheme = MaterialTheme.colorScheme
    val extended = DeptosExtendedTheme.colors
    Surface(color = scheme.background, contentColor = scheme.onBackground) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "Deptos Design System", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "1.250.000 Gs",
                style = MaterialTheme.typography.headlineMedium.tabular(),
                color = scheme.primary,
            )
            SwatchRow("Primary", scheme.primary, scheme.onPrimary)
            SwatchRow("Secondary", scheme.secondary, scheme.onSecondary)
            SwatchRow("Tertiary", scheme.tertiary, scheme.onTertiary)
            SwatchRow("Success", extended.successContainer, extended.onSuccessContainer)
            SwatchRow("Warning", extended.warningContainer, extended.onWarningContainer)
            SwatchRow("Error", scheme.errorContainer, scheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SyncStatusBadge(status = SyncStatus.PENDING_UPDATE)
                SyncStatusBadge(status = SyncStatus.FAILED_CONFLICT)
            }
            OfflineNoticeBanner(text = "Sin conexión. Mostrando datos guardados en el dispositivo.")
            EmptyStateCard(
                title = "Sin registros todavía",
                description = "Agregá tu primer elemento para comenzar a gestionar los alquileres.",
                iconRes = R.drawable.ic_building,
                actionLabel = "Agregar",
                onAction = {},
            )
        }
    }
}

@Composable
private fun SwatchRow(label: String, container: Color, content: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = container,
        contentColor = content,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Preview(name = "Design System Light", showBackground = true)
@Composable
private fun DesignSystemLightPreview() {
    DeptosTheme(darkTheme = false) {
        DesignSystemShowcase()
    }
}

@Preview(
    name = "Design System Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
)
@Composable
private fun DesignSystemDarkPreview() {
    DeptosTheme(darkTheme = true) {
        DesignSystemShowcase()
    }
}
