package com.deptos.android.feature.tenants

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.TenantStatus
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleTenant
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class TenantsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `list shows compact filter row, FAB, and opens filter sheet`() {
        var createClicks = 0
        val tenant = sampleTenant(
            localId = "t1",
            serverId = 10,
            name = "María López",
            reference = "CTR-2026-01",
            status = TenantStatus.ACTIVE,
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    TenantListScreen(
                        state = TenantsUiState(
                            loading = false,
                            tenants = listOf(tenant),
                            hasAnyData = true,
                            canWrite = true,
                        ),
                        onQueryChange = {},
                        onStatusChange = {},
                        onBuildingChange = {},
                        onSortChange = {},
                        onClearFilters = {},
                        onCreate = { createClicks++ },
                        onOpen = {},
                        onRetry = {},
                        onDiscard = {},
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("María López").assertIsDisplayed()
        composeRule.onNodeWithText("Filtros").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Filtros y orden").assertIsDisplayed()
        composeRule.onNodeWithText("Aplicar").assertHeightIsAtLeast(48.dp).performClick()

        composeRule.onNodeWithContentDescription("Nuevo inquilino")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, createClicks)
    }

    @Test
    fun `detail renders grouped summary, financial, and quick action cards`() {
        var backClicks = 0
        val lease = sampleLease(localId = "l1", serverId = 3, name = "Mensual 12")
        val tenant = sampleTenant(
            localId = "t1",
            serverId = 10,
            leaseId = 3,
            name = "Carlos Benítez",
            reference = "REF-402",
            depositBalance = "2500000.00",
            status = TenantStatus.ACTIVE,
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    TenantDetailScreen(
                        state = TenantsUiState(
                            loading = false,
                            detailLocalId = tenant.localId,
                            detail = tenant,
                            leases = listOf(lease),
                            canWrite = true,
                            isOnline = true,
                        ),
                        onBack = { backClicks++ },
                        onEdit = {},
                        onRequestDelete = {},
                        onConfirmDelete = {},
                        onCancelDelete = {},
                        onRetry = {},
                        onDiscard = {},
                        onRequestRenew = {},
                        onConfirmRenew = {},
                        onCancelRenew = {},
                        onAddDeposit = { _, _ -> },
                        onOpenTerminateDialog = {},
                        onCloseTerminateDialog = {},
                        onTerminationDateChange = {},
                        onTerminationRefundAmountChange = {},
                        onFillFullDepositRefund = {},
                        onTerminationRefundPaymentTypeChange = {},
                        onTerminationRefundReferenceChange = {},
                        onTerminationNotesChange = {},
                        onSubmitTermination = {},
                        onConsumeTerminationResult = {},
                        onOpenRents = {},
                        onOpenDocuments = { _, _ -> },
                        onOpenEmails = { _, _ -> },
                        onOpenEmailDialog = {},
                        onCloseEmailDialog = {},
                        onEmailToChange = {},
                        onEmailSubjectChange = {},
                        onEmailBodyChange = {},
                        onEmailKindChange = {},
                        onEmailTemplateSelect = {},
                        onEmailDocumentSelect = {},
                        onSubmitEmail = {},
                        onConsumeEmailSent = {},
                        onGenerateContractSummary = {},
                        onConsumeGeneratedPdf = {},
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("Volver")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, backClicks)

        composeRule.onNodeWithText("Carlos Benítez").assertIsDisplayed()
        composeRule.onNodeWithText("REF-402").assertIsDisplayed()
        composeRule.onNodeWithText("Resumen del contrato").assertIsDisplayed()
        composeRule.onNodeWithText("Resumen financiero").assertIsDisplayed()
        composeRule.onNodeWithText("₲ 2.500.000").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Acciones rápidas").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Ver alquileres").performScrollTo().assertIsDisplayed()
    }
}
