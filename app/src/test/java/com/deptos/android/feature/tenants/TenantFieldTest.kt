package com.deptos.android.feature.tenants

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TenantFieldTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `TenantField muestra helperText sin error y prioriza error cuando existe`() {
        var error by mutableStateOf<String?>(null)

        composeRule.setContent {
            TenantField(
                value = "10",
                label = "Alícuota IVA",
                enabled = true,
                helperText = "Porcentaje de IVA de 0 a 100 (ej. 10)",
                error = error,
                onChange = {},
            )
        }

        composeRule.onNodeWithText("Porcentaje de IVA de 0 a 100 (ej. 10)").assertIsDisplayed()

        error = "Alícuota IVA inválida."
        composeRule.onNodeWithText("Alícuota IVA inválida.").assertIsDisplayed()
        composeRule.onNodeWithText("Porcentaje de IVA de 0 a 100 (ej. 10)").assertDoesNotExist()
    }
}
