package com.deptos.android.feature.shell

import android.content.Context
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.R
import com.deptos.android.domain.navigation.NavSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainShellRoutingTest {
    private lateinit var graph: NavGraph

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = NavHostController(context)
        controller.navigatorProvider.addNavigator(ComposeNavigator())
        graph = controller.createGraph(startDestination = DashboardRoute) {
            composable<DashboardRoute> {}
            composable<RentsRoute> {}
            composable<TenantsRoute> {}
            composable<PropertiesRoute> {}
            composable<LeasesRoute> {}
            composable<AccessRoute> {}
            composable<SettingsRoute> {}
            composable<ActivityRoute> {}
            composable<SearchRoute> {}
            composable<OrganizationRoute> {}
            composable<DocumentsRoute> {}
            composable<TemplatesRoute> {}
            composable<EmailsRoute> {}
            composable<RemindersRoute> {}
            composable<PaymentMethodsRoute> {}
            composable<InvoiceSeriesRoute> {}
            composable<HelpRoute> {}
        }
    }

    private inline fun <reified T : Any> destination(): NavDestination {
        val dest = graph.findNode<T>()
        assertNotNull("Destination not registered for ${T::class.simpleName}", dest)
        return dest!!
    }

    @Test
    fun `core root routes show bottom bar and menu icon`() {
        val cases = listOf(
            Triple(destination<DashboardRoute>(), R.string.nav_dashboard, NavSection.DASHBOARD),
            Triple(destination<RentsRoute>(), R.string.nav_rents, NavSection.RENTS),
            Triple(destination<TenantsRoute>(), R.string.nav_tenants, NavSection.TENANTS),
            Triple(destination<PropertiesRoute>(), R.string.nav_properties, NavSection.PROPERTIES),
        )
        cases.forEach { (dest, expectedTitle, expectedSection) ->
            val meta = resolveRouteMeta(dest)
            assertEquals(expectedTitle, meta.titleRes)
            assertFalse(meta.isSubRoute)
            assertTrue(meta.showBottomBar)
            assertEquals(expectedSection, meta.drawerSection)
        }
    }

    @Test
    fun `secondary drawer roots hide bottom bar and keep menu icon`() {
        val cases = listOf(
            Triple(destination<LeasesRoute>(), R.string.nav_leases, NavSection.LEASES),
            Triple(destination<AccessRoute>(), R.string.nav_access, NavSection.ACCESS),
            Triple(destination<SettingsRoute>(), R.string.nav_settings, NavSection.SETTINGS),
        )
        cases.forEach { (dest, expectedTitle, expectedSection) ->
            val meta = resolveRouteMeta(dest)
            assertEquals(expectedTitle, meta.titleRes)
            assertFalse(meta.isSubRoute)
            assertFalse(meta.showBottomBar)
            assertEquals(expectedSection, meta.drawerSection)
        }
    }

    @Test
    fun `all subroutes have exact titles show back icon and hide bottom bar`() {
        val cases = listOf(
            Triple(destination<ActivityRoute>(), R.string.activity_title, NavSection.DASHBOARD),
            Triple(destination<DocumentsRoute>(), R.string.documents_title, NavSection.TENANTS),
            Triple(destination<TemplatesRoute>(), R.string.templates_title, NavSection.SETTINGS),
            Triple(destination<EmailsRoute>(), R.string.emails_title, NavSection.SETTINGS),
            Triple(destination<PaymentMethodsRoute>(), R.string.payment_methods_title, NavSection.SETTINGS),
            Triple(destination<InvoiceSeriesRoute>(), R.string.invoice_series_title, NavSection.SETTINGS),
            Triple(destination<RemindersRoute>(), R.string.reminders_title, NavSection.DASHBOARD),
            Triple(destination<HelpRoute>(), R.string.nav_help, NavSection.SETTINGS),
            Triple(destination<SearchRoute>(), R.string.nav_search, NavSection.SEARCH),
            Triple(destination<OrganizationRoute>(), R.string.nav_organization, NavSection.ORGANIZATION),
        )
        cases.forEach { (dest, expectedTitle, expectedSection) ->
            val meta = resolveRouteMeta(dest)
            assertEquals(expectedTitle, meta.titleRes)
            assertTrue(meta.isSubRoute)
            assertFalse(meta.showBottomBar)
            assertEquals(expectedSection, meta.drawerSection)
        }
    }

    @Test
    fun `back arrow only appears for subroutes with a previous back stack entry`() {
        val searchMeta = resolveRouteMeta(destination<SearchRoute>())
        val orgMeta = resolveRouteMeta(destination<OrganizationRoute>())
        val dashboardMeta = resolveRouteMeta(destination<DashboardRoute>())

        assertTrue(shouldShowBackArrow(searchMeta, hasPreviousEntry = true))
        assertFalse(shouldShowBackArrow(searchMeta, hasPreviousEntry = false))
        assertTrue(shouldShowBackArrow(orgMeta, hasPreviousEntry = true))
        assertFalse(shouldShowBackArrow(orgMeta, hasPreviousEntry = false))
        assertFalse(shouldShowBackArrow(dashboardMeta, hasPreviousEntry = true))
        assertFalse(shouldShowBackArrow(dashboardMeta, hasPreviousEntry = false))
    }
}
