package com.deptos.android.feature.activity

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.ActivityMonth
import com.deptos.android.domain.model.ActivityTenant
import com.deptos.android.domain.model.AnnualActivity
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `stepper de anio, tarjeta CSV colapsable y tabla mensual visible`() {
        var prevClicks = 0
        var nextClicks = 0
        val activity = AnnualActivity(
            year = 2026,
            tenants = listOf(
                ActivityTenant(
                    tenantId = 1,
                    tenantName = "Carlos López",
                    reference = "1A",
                    months = listOf(
                        ActivityMonth(month = 1, total = "1000000", paid = "1000000", balance = "0"),
                        ActivityMonth(month = 2, total = "1200000", paid = "500000", balance = "700000"),
                    ),
                ),
            ),
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    ActivityContent(
                        state = ActivityUiState(
                            year = 2026,
                            loading = false,
                            activity = activity,
                        ),
                        exportState = CsvExportUiState(),
                        onPreviousYear = { prevClicks++ },
                        onNextYear = { nextClicks++ },
                        onRefresh = {},
                        onClearError = {},
                        onExport = {},
                        onClearExportError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("2026").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Año anterior")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithContentDescription("Año siguiente")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)

        // Export card starts collapsed
        composeRule.onNodeWithText("Exportar CSV (2026)").assertIsDisplayed()
        composeRule.onNodeWithText("Altas de inquilinos").assertDoesNotExist()

        // Tenant monthly table is visible immediately
        composeRule.onNodeWithText("Carlos López").assertIsDisplayed()
        composeRule.onNodeWithText("₲ 700.000").performScrollTo().assertIsDisplayed()

        // Expand export card reveals 2x2 buttons
        composeRule.onNodeWithContentDescription("Mostrar opciones de exportación")
            .performClick()
        composeRule.onNodeWithText("Altas de inquilinos").assertIsDisplayed()
        composeRule.onNodeWithText("Bajas de inquilinos").assertIsDisplayed()
        composeRule.onNodeWithText("Liquidaciones").assertIsDisplayed()
        composeRule.onNodeWithText("Contabilidad").assertIsDisplayed()
    }

    @Test
    fun `muestra EmptyStateCard cuando no hay actividad`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    ActivityContent(
                        state = ActivityUiState(
                            year = 2026,
                            loading = false,
                            activity = AnnualActivity(year = 2026, tenants = emptyList()),
                        ),
                        exportState = CsvExportUiState(),
                        onPreviousYear = {},
                        onNextYear = {},
                        onRefresh = {},
                        onClearError = {},
                        onExport = {},
                        onClearExportError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Sin actividad").assertIsDisplayed()
        composeRule.onNodeWithText("No hay actividad para el año seleccionado.").assertIsDisplayed()
    }
}
