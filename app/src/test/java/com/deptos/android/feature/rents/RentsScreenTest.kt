package com.deptos.android.feature.rents

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentLineItem
import com.deptos.android.domain.model.RentLineKind
import com.deptos.android.domain.model.RentLineSource
import com.deptos.android.domain.model.RentMonthTotals
import com.deptos.android.domain.model.RentStatus
import com.deptos.android.domain.model.RentSummary
import com.deptos.android.domain.model.RentTotal
import com.deptos.android.ui.theme.DeptosTheme
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class RentsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `list shows badge, charge only for unpaid, and credit label for negative remaining`() {
        val unpaidRent = RentSummary(
            id = 1,
            tenantId = 10,
            tenantName = "Ana Pérez",
            term = 2026120000L,
            year = 2026,
            month = 12,
            periodStart = "2026-12-01",
            periodEnd = "2026-12-31",
            dueDate = "2026-12-10",
            preTaxAmount = BigDecimal("2500000.00"),
            charges = BigDecimal.ZERO,
            debts = BigDecimal.ZERO,
            discount = BigDecimal.ZERO,
            vat = BigDecimal.ZERO,
            balance = BigDecimal.ZERO,
            grandTotal = BigDecimal("2500000.00"),
            payment = BigDecimal.ZERO,
            remaining = BigDecimal("2500000.00"),
            status = RentStatus.UNPAID,
            propertyNames = listOf("Torre Sol · 2A"),
        )
        val creditRent = RentSummary(
            id = 2,
            tenantId = 20,
            tenantName = "Luis Gómez",
            term = 2026120000L,
            year = 2026,
            month = 12,
            periodStart = "2026-12-01",
            periodEnd = "2026-12-31",
            dueDate = "2026-12-10",
            preTaxAmount = BigDecimal("1800000.00"),
            charges = BigDecimal.ZERO,
            debts = BigDecimal.ZERO,
            discount = BigDecimal.ZERO,
            vat = BigDecimal.ZERO,
            balance = BigDecimal.ZERO,
            grandTotal = BigDecimal("1800000.00"),
            payment = BigDecimal("2300000.00"),
            remaining = BigDecimal("-500000.00"),
            status = RentStatus.PAID,
            propertyNames = listOf("Torre Sol · 3B"),
        )
        val items = listOf(unpaidRent, creditRent)
        val totals = RentMonthTotals.fromItems(items)

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    RentsListScreen(
                        state = RentsUiState(
                            loading = false,
                            year = 2026,
                            month = 12,
                            canWrite = true,
                            isOnline = true,
                            rents = items,
                            totals = totals,
                        ),
                        onQueryChange = {},
                        onPreviousMonth = {},
                        onNextMonth = {},
                        onSelectPeriod = { _, _ -> },
                        onStatusChange = {},
                        onBuildingChange = {},
                        onClearFilters = {},
                        onClearTenantFilter = {},
                        onRefresh = {},
                        onOpenDetail = { _, _ -> },
                        onQuickCharge = { _, _, _ -> },
                        onClearError = {},
                    )
                }
            }
        }

        // Status badges rendered
        composeRule.onNodeWithText("Ana Pérez").assertIsDisplayed()
        composeRule.onNodeWithText("Luis Gómez").assertIsDisplayed()
        composeRule.onAllNodesWithText("Impago").assertCountEquals(2) // filter chip + badge
        composeRule.onAllNodesWithText("Pagado").assertCountEquals(2) // filter chip + badge

        // Cobrar shown only once (for unpaid card, hidden for paid card)
        composeRule.onAllNodesWithText("Cobrar").assertCountEquals(1)
        composeRule.onNodeWithText("Ver detalle").assertIsDisplayed()

        // Negative remaining rendered cleanly as credit balance once (badge only, no duplicate label)
        composeRule.onAllNodesWithText("Saldo a favor").assertCountEquals(1)
        composeRule.onNodeWithText("Saldo a favor").assertIsDisplayed()
        composeRule.onNodeWithText("₲ 500.000").assertIsDisplayed()
        composeRule.onAllNodesWithText("-₲ 500.000").assertCountEquals(0)
    }

    @Test
    fun `clicking period pill opens PeriodPickerSheet`() {
        var selectedPeriod: Pair<Int, Int>? = null

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    RentsListScreen(
                        state = RentsUiState(
                            loading = false,
                            year = 2026,
                            month = 12,
                            rents = emptyList(),
                            totals = RentMonthTotals.fromItems(emptyList()),
                        ),
                        onQueryChange = {},
                        onPreviousMonth = {},
                        onNextMonth = {},
                        onSelectPeriod = { y, m -> selectedPeriod = y to m },
                        onStatusChange = {},
                        onBuildingChange = {},
                        onClearFilters = {},
                        onClearTenantFilter = {},
                        onRefresh = {},
                        onOpenDetail = { _, _ -> },
                        onQuickCharge = { _, _, _ -> },
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("2026/12").assertHeightIsAtLeast(32.dp).performClick()
        composeRule.onNodeWithText("Seleccionar año y mes").assertIsDisplayed()
        composeRule.onNodeWithText("Mar").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithText("Aplicar").assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(2026 to 3, selectedPeriod)
    }

    @Test
    fun `detail renders back icon, breakdown amounts, and Registrar pago CTA`() {
        var backClicks = 0
        var paymentClicks = 0
        val detail = RentDetail(
            id = 1,
            tenantId = 10,
            tenantName = "Ana Pérez",
            term = 2026120000L,
            year = 2026,
            month = 12,
            periodStart = "2026-12-01",
            periodEnd = "2026-12-31",
            dueDate = "2026-12-10",
            status = RentStatus.UNPAID,
            preTaxAmounts = listOf(
                RentLineItem(
                    id = 1,
                    kind = RentLineKind.PRE_TAX,
                    source = RentLineSource.CONTRACT,
                    description = "Renta Depto 2A",
                    amount = BigDecimal("2500000.00"),
                ),
            ),
            charges = emptyList(),
            debts = emptyList(),
            discounts = emptyList(),
            vats = emptyList(),
            payments = emptyList(),
            total = RentTotal(
                preTaxAmount = BigDecimal("2500000.00"),
                charges = BigDecimal.ZERO,
                debts = BigDecimal.ZERO,
                discount = BigDecimal.ZERO,
                vat = BigDecimal.ZERO,
                balance = BigDecimal.ZERO,
                grandTotal = BigDecimal("2500000.00"),
                payment = BigDecimal.ZERO,
                remaining = BigDecimal("2500000.00"),
            ),
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    RentDetailScreen(
                        state = RentsUiState(
                            loading = false,
                            canWrite = true,
                            isOnline = true,
                            selectedTenantId = 10,
                            selectedTerm = 2026120000L,
                            detail = detail,
                        ),
                        onBack = { backClicks++ },
                        onRefresh = {},
                        onOpenPreviousPeriod = {},
                        onOpenPaymentDialog = { paymentClicks++ },
                        onClosePaymentDialog = {},
                        onAmountChange = {},
                        onDateChange = {},
                        onTypeChange = {},
                        onPaymentMethodSelect = {},
                        onOpenNewPaymentMethod = {},
                        onCloseNewPaymentMethod = {},
                        onNewPaymentMethodNameChange = {},
                        onConfirmNewPaymentMethod = {},
                        onReferenceChange = {},
                        onFillRemaining = {},
                        onSubmitPayment = {},
                        onConsumeSaved = {},
                        onOpenAdjustmentsDialog = {},
                        onCloseAdjustmentsDialog = {},
                        onAddAdjustmentDebt = {},
                        onRemoveAdjustmentDebt = {},
                        onDebtDescriptionChange = { _, _ -> },
                        onDebtAmountChange = { _, _ -> },
                        onAddAdjustmentDiscount = {},
                        onRemoveAdjustmentDiscount = {},
                        onDiscountDescriptionChange = { _, _ -> },
                        onDiscountAmountChange = { _, _ -> },
                        onSubmitAdjustments = {},
                        onConsumeAdjustmentsSaved = {},
                        onGenerateRentNotice = {},
                        onGeneratePaymentReceipt = {},
                        onConsumeGeneratedPdf = {},
                        onOpenWhatsApp = {},
                        onConsumeWhatsAppUrl = {},
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("Volver")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, backClicks)

        composeRule.onNodeWithText("Renta Depto 2A", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("₲ 2.500.000").fetchSemanticsNodes().let { nodes ->
            assertEquals(true, nodes.isNotEmpty())
        }

        composeRule.onNodeWithText("Registrar pago")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, paymentClicks)
    }
}
