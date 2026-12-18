package com.deptos.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LabeledCheckboxRowTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `LabeledCheckboxRow tiene altura minima de 48dp y alterna estado al tocar`() {
        var checked by mutableStateOf(false)

        composeRule.setContent {
            LabeledCheckboxRow(
                label = "Aplica IVA",
                checked = checked,
                enabled = true,
                onCheckedChange = { checked = it },
            )
        }

        val node = composeRule.onNodeWithText("Aplica IVA")
        node.assertHeightIsAtLeast(48.dp)
        node.performClick()
        assertTrue(checked)
    }
}
