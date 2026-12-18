package com.deptos.android.core.i18n

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import com.deptos.android.MainActivity
import com.deptos.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalizedContentTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun `MainActivity arranca con LocalizedContent y hiltViewModel sin crash`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
        }
    }

    @Test
    fun `LocalizedContent preserva contexto de ComponentActivity y actualiza idioma en recursos`() {
        var resolvedContext: Context? = null
        var resolvedResourceText: String? = null
        var language by mutableStateOf(AppLanguage.PORTUGUESE)

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    LocalizedContent(language) {
                        resolvedContext = LocalContext.current
                        resolvedResourceText = stringResource(R.string.login_subtitle)
                        Text(resolvedResourceText!!)
                    }
                }
            }

            composeRule.onNodeWithText("Gestão de aluguéis da sua organização").assertIsDisplayed()
            assertEquals("Gestão de aluguéis da sua organização", resolvedResourceText)
            val ptContext = requireNotNull(resolvedContext)
            assertEquals("Gestão de aluguéis da sua organização", ptContext.getString(R.string.login_subtitle))
            scenario.onActivity { activity ->
                val wrapsActivity = generateSequence(ptContext) { (it as? ContextWrapper)?.baseContext }
                    .any { it === activity }
                assertTrue("LocalContext debe envolver a la ComponentActivity", wrapsActivity)
            }

            language = AppLanguage.SPANISH
            composeRule.onNodeWithText("Gestión de alquileres de tu organización").assertIsDisplayed()
            assertEquals("Gestión de alquileres de tu organización", resolvedResourceText)
            assertEquals(
                "Gestión de alquileres de tu organización",
                requireNotNull(resolvedContext).getString(R.string.login_subtitle),
            )
        }
    }
}
