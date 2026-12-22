package com.deptos.android.feature.templates

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.deptos.android.R
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class TemplatesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `shows FAB and empty state card when templates list is empty`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    TemplatesContent(
                        state = TemplatesUiState(
                            loading = false,
                            templates = emptyList(),
                            canWrite = true,
                        ),
                        onQueryChange = {},
                        onKindFilterChange = {},
                        onRefresh = {},
                        onOpenCreateForm = {},
                        onOpenEditForm = {},
                        onDelete = {},
                        onClearError = {},
                        onFormChange = {},
                        onSubmit = {},
                        onCloseForm = {},
                    )
                }
            }
        }

        val activity = composeRule.activity
        composeRule.onAllNodesWithText(activity.getString(R.string.templates_title)).assertCountEquals(0)
        composeRule.onNodeWithContentDescription(activity.getString(R.string.templates_new)).assertIsDisplayed()
        composeRule.onNodeWithText(activity.getString(R.string.templates_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithText(activity.getString(R.string.templates_empty)).assertIsDisplayed()
    }
}
