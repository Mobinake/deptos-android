package com.deptos.android.feature.reminders

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.ReminderRentStatus
import com.deptos.android.domain.model.TenantReminder
import com.deptos.android.domain.model.UnpaidRentReminder
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemindersScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `muestra los tres filtros de dias y EmptyStateCard cuando no hay recordatorios`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    RemindersContent(
                        state = RemindersUiState(
                            loading = false,
                            refreshing = false,
                            reminders = emptyList(),
                        ),
                        onUnpaidDaysChange = {},
                        onContractDaysChange = {},
                        onDocumentDaysChange = {},
                        onApplyThresholds = {},
                        onRefresh = {},
                        onOpenWhatsapp = {},
                        onOpenTenant = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Días de anticipación").assertIsDisplayed()
        composeRule.onNodeWithText("Impagos").assertIsDisplayed()
        composeRule.onNodeWithText("Contrato").assertIsDisplayed()
        composeRule.onNodeWithText("Documentos").assertIsDisplayed()
        composeRule.onNodeWithText("Aplicar")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithText("Todo al día").assertIsDisplayed()
        composeRule.onNodeWithText("No hay recordatorios pendientes con estos umbrales.")
            .assertIsDisplayed()
    }

    @Test
    fun `muestra badge de deuda, mensaje y accion WhatsApp cuando hay recordatorios`() {
        val reminder = TenantReminder(
            tenantId = 7,
            tenantName = "Ana Pérez",
            tenantUrl = null,
            phone = "+595 981 123456",
            phoneValid = true,
            waUrl = "https://wa.me/595981123456?text=Hola",
            totalDebt = "1470000.00",
            unpaidRents = listOf(
                UnpaidRentReminder(
                    term = 20261001,
                    periodStart = "2026-10-01",
                    dueDate = "2026-10-05",
                    daysOverdue = 10,
                    amount = "1470000.00",
                    status = ReminderRentStatus.UNPAID,
                ),
            ),
            contract = null,
            documents = emptyList(),
            message = "Hola Ana Pérez, saldo ₲ 1.470.000",
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    RemindersContent(
                        state = RemindersUiState(
                            loading = false,
                            refreshing = false,
                            reminders = listOf(reminder),
                        ),
                        onUnpaidDaysChange = {},
                        onContractDaysChange = {},
                        onDocumentDaysChange = {},
                        onApplyThresholds = {},
                        onRefresh = {},
                        onOpenWhatsapp = {},
                        onOpenTenant = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Ana Pérez").assertIsDisplayed()
        composeRule.onNodeWithText("Deuda total: ₲ 1.470.000").assertIsDisplayed()
        composeRule.onNodeWithText("Hola Ana Pérez, saldo ₲ 1.470.000")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Abrir WhatsApp")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }
}
