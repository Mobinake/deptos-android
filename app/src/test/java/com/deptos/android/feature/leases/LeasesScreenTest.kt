package com.deptos.android.feature.leases

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.core.session.SessionState
import com.deptos.android.testing.FakeAuthGateway
import com.deptos.android.testing.FakeLeaseRepository
import com.deptos.android.testing.ownerUser
import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.testJson
import com.deptos.android.ui.theme.DeptosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class LeasesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `search input forwards query and FAB triggers create`() {
        var lastQuery = ""
        var createClicks = 0
        val lease = sampleLease(localId = "l1", serverId = 1, name = "Plan Mensual", active = true)

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    LeaseListScreen(
                        state = LeasesUiState(
                            loading = false,
                            leases = listOf(lease),
                            hasAnyData = true,
                            canWrite = true,
                        ),
                        onQueryChange = { lastQuery = it },
                        onActiveFilterChange = {},
                        onSortOrderChange = {},
                        onClearFilters = {},
                        onCreate = { createClicks++ },
                        onOpen = {},
                        onRetry = {},
                        onDiscard = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Plan Mensual").assertIsDisplayed()
        composeRule.onNodeWithText("Buscar por nombre o descripción").performTextInput("Anual")
        assertEquals("Anual", lastQuery)

        composeRule.onNodeWithContentDescription("Nuevo plan")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, createClicks)
    }

    @Test
    fun `view model filters leases by query and clears query with clearFilters`() = runTest {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val repository = FakeLeaseRepository(
                listOf(
                    sampleLease(localId = "l1", name = "Mensual Residencial", active = true)
                        .copy(description = "Vivienda familiar"),
                    sampleLease(localId = "l2", name = "Anual Comercial", active = true)
                        .copy(description = "Oficina o local"),
                ),
            )
            val vm = LeasesViewModel(
                repository = repository,
                auth = FakeAuthGateway(SessionState.LoggedIn(ownerUser())),
                savedStateHandle = SavedStateHandle(),
                json = testJson,
            )

            vm.onQueryChange("comercial")
            assertEquals(listOf("l2"), vm.uiState.value.leases.map { it.localId })

            vm.onQueryChange("familiar")
            assertEquals(listOf("l1"), vm.uiState.value.leases.map { it.localId })

            vm.clearFilters()
            assertFalse(vm.uiState.value.hasActiveFilters)
            assertEquals(2, vm.uiState.value.leases.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `detail renders back icon and lease metadata`() {
        var backClicks = 0
        val lease = sampleLease(
            localId = "l1",
            serverId = 1,
            name = "Plan Semestral",
            numberOfTerms = 6,
            active = true,
            autoRenew = true,
        )

        composeRule.setContent {
            DeptosTheme {
                LocalizedContent(AppLanguage.SPANISH) {
                    LeaseDetailScreen(
                        state = LeasesUiState(
                            loading = false,
                            detailVisible = true,
                            detailLease = lease,
                            canWrite = false,
                        ),
                        onBack = { backClicks++ },
                        onRetry = {},
                        onDiscard = {},
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription("Volver")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, backClicks)

        composeRule.onNodeWithText("Plan Semestral").assertIsDisplayed()
        composeRule.onNodeWithText("6").assertIsDisplayed()
    }
}
