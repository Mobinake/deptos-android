package com.deptos.android.feature.billing

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.ReceiptSeries
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BillingDeleteConfirmationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `InvoiceSeriesCard pide confirmacion antes de invocar onDelete`() {
        var deletedCount = 0
        val series = ReceiptSeries(
            id = 1,
            name = "Serie A",
            prefix = "001-001",
            initialNumber = 1,
            nextNumber = 10,
            active = true,
        )

        composeRule.setContent {
            InvoiceSeriesCard(
                series = series,
                enabled = true,
                onToggle = {},
                onDelete = { deletedCount += 1 },
            )
        }

        composeRule.onNodeWithText("Eliminar").performClick()
        assertEquals(0, deletedCount)
        composeRule.onNodeWithText("¿Eliminar la serie \"Serie A\"?").assertIsDisplayed()

        composeRule.onNodeWithText("Cerrar").performClick()
        assertEquals(0, deletedCount)

        composeRule.onNodeWithText("Eliminar").performClick()
        composeRule.onNode(hasText("Eliminar") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        assertEquals(1, deletedCount)
    }

    @Test
    fun `PaymentMethodCard pide confirmacion antes de invocar onDelete`() {
        var deletedCount = 0
        val method = PaymentMethod(
            id = 2,
            name = "Transferencia",
            code = "TRF",
            isStandard = false,
            active = true,
        )

        composeRule.setContent {
            PaymentMethodCard(
                method = method,
                enabled = true,
                onToggle = {},
                onDelete = { deletedCount += 1 },
            )
        }

        composeRule.onNodeWithText("Eliminar").performClick()
        assertEquals(0, deletedCount)
        composeRule.onNodeWithText("¿Eliminar el método de pago \"Transferencia\"?").assertIsDisplayed()

        composeRule.onNodeWithText("Cerrar").performClick()
        assertEquals(0, deletedCount)

        composeRule.onNodeWithText("Eliminar").performClick()
        composeRule.onNode(hasText("Eliminar") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        assertEquals(1, deletedCount)
    }
}
