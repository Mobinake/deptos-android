package com.deptos.android.feature.organization

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrganizationDiscardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `BackHandler pide confirmacion cuando hay cambios sin guardar en OrganizationFormContent`() {
        var discarded = 0
        var state by mutableStateOf(
            OrganizationUiState(
                loading = false,
                canEdit = true,
                hasChanges = true,
            ),
        )

        composeRule.setContent {
            OrganizationFormContent(
                state = state,
                onFormChange = {},
                onSubmit = {},
                onDiscard = { discarded += 1 },
            )
        }

        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.onNodeWithText("¿Descartar cambios sin guardar?").assertIsDisplayed()
        assertEquals(0, discarded)

        composeRule.onNodeWithText("Seguir editando").performClick()
        composeRule.onNodeWithText("¿Descartar cambios sin guardar?").assertDoesNotExist()
        assertEquals(0, discarded)

        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.onNodeWithText("Descartar").performClick()
        assertEquals(1, discarded)
    }

    @Test
    fun `checkbox Es una empresa esta fusionado con etiqueta y altura minima de 48dp`() {
        var form by mutableStateOf(OrganizationForm(isCompany = false))

        composeRule.setContent {
            OrganizationFormContent(
                state = OrganizationUiState(
                    loading = false,
                    canEdit = true,
                    form = form,
                ),
                onFormChange = { form = it },
                onSubmit = {},
                onDiscard = {},
            )
        }

        val node = composeRule.onNodeWithText("Es una empresa")
        node.assertIsToggleable()
        node.assertHeightIsAtLeast(48.dp)
        node.performClick()
        assertEquals(true, form.isCompany)
    }
}
