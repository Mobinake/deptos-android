package com.deptos.android.feature.properties

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyKind
import com.deptos.android.testing.sampleProperty
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PropertiesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `list shows compact filter row, opens filter sheet, and shows FAB`() {
        var createClicks = 0
        val vacant = sampleProperty(
            localId = "p1",
            serverId = 1,
            name = "Depto 2A",
            type = PropertyKind.APARTMENT,
            price = "2500000.00",
            status = Property.STATUS_VACANT,
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    PropertyListScreen(
                        state = PropertiesUiState(
                            loading = false,
                            properties = listOf(vacant),
                            hasAnyData = true,
                            canWrite = true,
                            kindFilter = PropertyKind.APARTMENT,
                            statusFilter = PropertyStatusFilter.VACANT,
                        ),
                        onQueryChange = {},
                        onKindChange = {},
                        onStatusChange = {},
                        onBuildingChange = {},
                        onFloorChange = {},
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

        composeRule.onNodeWithText("Depto 2A").assertIsDisplayed()
        composeRule.onNodeWithText("Filtros (2)").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Filtros y orden").assertIsDisplayed()
        composeRule.onNodeWithText("Tipo").assertIsDisplayed()
        composeRule.onNodeWithText("Ordenar por").assertIsDisplayed()
        composeRule.onNodeWithText("Aplicar").assertHeightIsAtLeast(48.dp).performClick()

        composeRule.onNodeWithContentDescription("Nueva propiedad")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, createClicks)
    }

    @Test
    fun `empty list renders EmptyStateCard`() {
        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    PropertyListScreen(
                        state = PropertiesUiState(
                            loading = false,
                            properties = emptyList(),
                            hasAnyData = false,
                            canWrite = true,
                        ),
                        onQueryChange = {},
                        onKindChange = {},
                        onStatusChange = {},
                        onBuildingChange = {},
                        onFloorChange = {},
                        onSortChange = {},
                        onClearFilters = {},
                        onCreate = {},
                        onOpen = {},
                        onRetry = {},
                        onDiscard = {},
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Sin propiedades").assertIsDisplayed()
        composeRule.onNodeWithText("Todavía no hay propiedades.").assertIsDisplayed()
    }

    @Test
    fun `detail renders back icon and grouped cards`() {
        var backClicks = 0
        val property = sampleProperty(
            localId = "p1",
            serverId = 1,
            name = "Torre Sol 4B",
            city = "Asunción",
            price = "3000000.00",
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    PropertyDetailScreen(
                        state = PropertiesUiState(
                            loading = false,
                            detailLocalId = property.localId,
                            detail = property,
                            canWrite = true,
                        ),
                        onBack = { backClicks++ },
                        onEdit = {},
                        onDuplicate = {},
                        onRequestDelete = {},
                        onConfirmDelete = {},
                        onCancelDelete = {},
                        onRetry = {},
                        onDiscard = {},
                        onClearError = {},
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("Volver")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, backClicks)

        composeRule.onNodeWithText("Torre Sol 4B").assertIsDisplayed()
        composeRule.onNodeWithText("Información general").assertIsDisplayed()
        composeRule.onNodeWithText("Ubicación y tarifa").assertIsDisplayed()
    }
}
