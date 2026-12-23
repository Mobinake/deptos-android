package com.deptos.android.feature.auth

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
class SignupScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `shows loading indicator inside submit button when submitting`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    SignupContent(
                        state = SignupUiState(
                            signupOpen = true,
                            submitting = true,
                        ),
                        onFirstnameChange = {},
                        onLastnameChange = {},
                        onEmailChange = {},
                        onRealmNameChange = {},
                        onPasswordChange = {},
                        onSubmit = {},
                        onBack = {},
                    )
                }
            }
        }

        val loadingDesc = composeRule.activity.getString(R.string.loading_content_description)
        composeRule.onNodeWithContentDescription(loadingDesc).assertIsDisplayed()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.signup_in_progress),
        ).assertIsNotEnabled()
    }
}
