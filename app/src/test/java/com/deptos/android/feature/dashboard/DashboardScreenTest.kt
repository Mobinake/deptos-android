package com.deptos.android.feature.dashboard

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.DashboardMonth
import com.deptos.android.domain.model.DashboardPeriod
import com.deptos.android.domain.model.DashboardProperties
import com.deptos.android.domain.model.DashboardSummary
import com.deptos.android.feature.help.HelpStep
import com.deptos.android.feature.help.HelpStepState
import com.deptos.android.feature.help.HelpUiState
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class DashboardScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun sampleSummary(): DashboardSummary = DashboardSummary(
        period = DashboardPeriod(year = 2026, month = 10),
        properties = DashboardProperties(
            total = 10,
            occupied = 8,
            vacant = 2,
            occupancyRate = "80",
        ),
        month = DashboardMonth(
            expected = "10000000",
            collected = "7500000",
            pending = "2500000",
        ),
    )

    private fun allSteps(completed: Boolean): HelpUiState = HelpUiState(
        steps = HelpStep.entries.map { HelpStepState(step = it, completed = completed) },
        loading = false,
        collapsed = false,
    )

    @Test
    fun `KPIs aparecen antes de Primeros pasos completado y botones miden al menos 48dp`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    DashboardContent(
                        state = DashboardUiState(
                            loading = false,
                            summaryLoading = false,
                            summary = sampleSummary(),
                        ),
                        helpState = allSteps(completed = true),
                        onRefresh = {},
                        onToggleHelpCollapsed = {},
                        onOpenHelpStep = {},
                        onOpenActivity = {},
                        onOpenReminders = {},
                        onClearError = {},
                        onRequestRenew = {},
                        onConfirmRenew = {},
                        onCancelRenew = {},
                        onOpenContractTenant = {},
                    )
                }
            }
        }

        val kpiNode = composeRule.onNodeWithText("Ingresos del mes (2026/10)").assertIsDisplayed()
        val firstStepsTitleNode = composeRule
            .onNodeWithText("Primeros pasos")
            .assertIsDisplayed()
        val firstStepsProgressNode = composeRule
            .onNodeWithText("5 de 5 completados")
            .assertIsDisplayed()

        val kpiTop = kpiNode.fetchSemanticsNode().boundsInRoot.top
        val firstStepsTitleBounds = firstStepsTitleNode.fetchSemanticsNode().boundsInRoot
        val firstStepsProgressBounds = firstStepsProgressNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected KPIs ($kpiTop) above completed Primeros pasos (${firstStepsTitleBounds.top})",
            kpiTop < firstStepsTitleBounds.top,
        )
        assertTrue(
            "Expected Primeros pasos title (${firstStepsTitleBounds.bottom}) stacked above progress (${firstStepsProgressBounds.top})",
            firstStepsTitleBounds.top < firstStepsProgressBounds.top,
        )

        composeRule.onNodeWithText("Mostrar")
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        composeRule.onNodeWithText("Ocultar")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeRule.onAllNodesWithText("Revisar")[0]
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `Primeros pasos incompleto se mantiene arriba de los KPIs`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    DashboardContent(
                        state = DashboardUiState(
                            loading = false,
                            summaryLoading = false,
                            summary = sampleSummary(),
                        ),
                        helpState = HelpUiState(
                            steps = HelpStep.entries.mapIndexed { index, step ->
                                HelpStepState(step = step, completed = index < 2)
                            },
                            loading = false,
                            collapsed = false,
                        ),
                        onRefresh = {},
                        onToggleHelpCollapsed = {},
                        onOpenHelpStep = {},
                        onOpenActivity = {},
                        onOpenReminders = {},
                        onClearError = {},
                        onRequestRenew = {},
                        onConfirmRenew = {},
                        onCancelRenew = {},
                        onOpenContractTenant = {},
                    )
                }
            }
        }

        val firstStepsTop = composeRule.onNodeWithText("Primeros pasos")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot.top
        val kpiTop = composeRule.onNodeWithText("Ingresos del mes (2026/10)")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot.top

        assertTrue(
            "Expected incomplete Primeros pasos ($firstStepsTop) above KPIs ($kpiTop)",
            firstStepsTop < kpiTop,
        )
        composeRule.onNodeWithText("Ocultar").assertHeightIsAtLeast(48.dp)
        composeRule.onAllNodesWithText("Ir")[0].assertHeightIsAtLeast(48.dp)
    }
}
