package com.deptos.android.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class SettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `no duplicate settings title and account and language cards span full width`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    SettingsContent(
                        state = SettingsUiState(language = AppLanguage.SPANISH),
                        onCurrentPasswordChange = {},
                        onNewPasswordChange = {},
                        onRepeatPasswordChange = {},
                        onChangePassword = {},
                        onServerUrlChange = {},
                        onSaveServerUrl = {},
                        onRequestLogout = {},
                        onCancelLogout = {},
                        onConfirmLogout = {},
                        onOpenOrganization = {},
                        onOpenAccess = {},
                    )
                }
            }
        }

        composeRule.onAllNodesWithText("Ajustes").assertCountEquals(0)

        val density = composeRule.density
        val minExpectedPx = with(density) { 360.dp.toPx() }
        val maxExpectedPx = with(density) { 384.dp.toPx() }

        listOf("Cuenta", "Idioma").forEach { sectionTitle ->
            val cardNode: SemanticsNode? = composeRule
                .onNodeWithText(sectionTitle)
                .fetchSemanticsNode()
                .parent
            assertNotNull("Expected card semantics parent for $sectionTitle", cardNode)
            val widthPx = cardNode!!.boundsInRoot.width
            assertTrue(
                "Expected $sectionTitle card width in [$minExpectedPx, $maxExpectedPx] px, got $widthPx",
                widthPx in minExpectedPx..maxExpectedPx,
            )
        }
    }
}
