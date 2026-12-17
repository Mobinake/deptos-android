package com.deptos.android.feature.shell

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.deptos.android.R
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.navigation.NavSection
import com.deptos.android.domain.navigation.visibleSections
import com.deptos.android.feature.access.AccessScreen
import com.deptos.android.feature.activity.ActivityScreen
import com.deptos.android.feature.dashboard.DashboardScreen
import com.deptos.android.feature.help.HelpScreen
import com.deptos.android.feature.help.HelpStep
import com.deptos.android.feature.leases.LeasesScreen
import com.deptos.android.feature.organization.OrganizationScreen
import com.deptos.android.feature.properties.PropertiesScreen
import com.deptos.android.feature.rents.RentsScreen
import com.deptos.android.feature.search.SearchScreen
import com.deptos.android.feature.tenants.TenantsScreen
import com.deptos.android.feature.settings.SettingsScreen
import com.deptos.android.ui.ForbiddenScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(user: UserAccount) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val sections = remember(user) { visibleSections(user) }
    val currentEntry by navController.currentBackStackEntryAsState()
    val selected = currentEntry.currentSection()
    val onHelp = currentEntry?.destination?.hasRoute<HelpRoute>() == true
    val titleRes = if (onHelp) R.string.nav_help else selected.labelRes

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = user.fullName.ifBlank { user.email },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(24.dp),
                )
                sections.forEach { section ->
                    NavigationDrawerItem(
                        label = { Text(stringResource(section.labelRes)) },
                        selected = !onHelp && section == selected,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(section.route()) {
                                popUpTo(navController.graph.startDestinationId) {
                                    inclusive = false
                                }
                                launchSingleTop = true
                            }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.nav_help)) },
                    selected = onHelp,
                    onClick = {
                        scope.launch { drawerState.close() }
                        navController.navigate(HelpRoute) {
                            launchSingleTop = true
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(titleRes)) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                Icons.Filled.Menu,
                                contentDescription = stringResource(R.string.nav_open_menu),
                            )
                        }
                    },
                    actions = {
                        val helpLabel = stringResource(R.string.nav_help)
                        IconButton(
                            onClick = {
                                navController.navigate(HelpRoute) { launchSingleTop = true }
                            },
                        ) {
                            Text(
                                text = "?",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { contentDescription = helpLabel },
                            )
                        }
                        if (user.hasPermission(Permissions.REALM_VIEW)) {
                            IconButton(
                                onClick = {
                                    navController.navigate(SearchRoute) { launchSingleTop = true }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Search,
                                    contentDescription = stringResource(R.string.nav_search),
                                )
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = PropertiesRoute,
                modifier = Modifier.padding(innerPadding),
            ) {
                composable<PropertiesRoute> {
                    if (user.hasPermission(Permissions.PROPERTY_VIEW)) {
                        PropertiesScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<LeasesRoute> {
                    if (user.hasPermission(Permissions.LEASE_VIEW)) {
                        LeasesScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<TenantsRoute> {
                    if (user.hasPermission(Permissions.TENANT_VIEW)) {
                        TenantsScreen(
                            onOpenRents = if (user.hasPermission(Permissions.RENT_VIEW)) {
                                { tenantServerId ->
                                    navController.navigate(RentsRoute(tenantId = tenantServerId)) {
                                        launchSingleTop = true
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<RentsRoute> {
                    if (user.hasPermission(Permissions.RENT_VIEW)) {
                        RentsScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<DashboardRoute> {
                    if (user.hasPermission(Permissions.DASHBOARD_VIEW)) {
                        DashboardScreen(
                            onOpenTenant = { localId ->
                                navController.navigate(TenantsRoute(openLocalId = localId)) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenHelpStep = { step ->
                                val route: Any = when (step) {
                                    HelpStep.ORGANIZATION -> if (user.hasPermission(Permissions.REALM_MANAGE)) {
                                        OrganizationRoute
                                    } else {
                                        SettingsRoute
                                    }
                                    HelpStep.LEASE_TEMPLATE -> LeasesRoute
                                    HelpStep.PROPERTY -> PropertiesRoute
                                    HelpStep.TENANT -> TenantsRoute()
                                    HelpStep.RENTS -> RentsRoute()
                                }
                                navController.navigate(route) { launchSingleTop = true }
                            },
                            onOpenActivity = {
                                navController.navigate(ActivityRoute) { launchSingleTop = true }
                            },
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<ActivityRoute> {
                    if (user.hasPermission(Permissions.DASHBOARD_VIEW)) {
                        ActivityScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<SearchRoute> {
                    if (user.hasPermission(Permissions.REALM_VIEW)) {
                        SearchScreen(
                            onOpenProperty = { navController.navigate(PropertiesRoute) { launchSingleTop = true } },
                            onOpenLease = { navController.navigate(LeasesRoute) { launchSingleTop = true } },
                            onOpenTenant = { navController.navigate(TenantsRoute()) { launchSingleTop = true } },
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<OrganizationRoute> {
                    if (user.hasPermission(Permissions.REALM_MANAGE)) {
                        OrganizationScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<AccessRoute> {
                    if (user.hasPermission(Permissions.REALM_MANAGE_MEMBERS)) {
                        AccessScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<SettingsRoute> {
                    SettingsScreen(
                        onOpenOrganization = { navController.navigate(OrganizationRoute) { launchSingleTop = true } },
                        onOpenAccess = { navController.navigate(AccessRoute) { launchSingleTop = true } },
                        onOpenHelp = { navController.navigate(HelpRoute) { launchSingleTop = true } },
                    )
                }
                composable<HelpRoute> {
                    HelpScreen()
                }
            }
        }
    }
}

private fun NavBackStackEntry?.currentSection(): NavSection {
    val entry = this ?: return NavSection.PROPERTIES
    return when {
        entry.destination.hasRoute<PropertiesRoute>() -> NavSection.PROPERTIES
        entry.destination.hasRoute<LeasesRoute>() -> NavSection.LEASES
        entry.destination.hasRoute<TenantsRoute>() -> NavSection.TENANTS
        entry.destination.hasRoute<RentsRoute>() -> NavSection.RENTS
        entry.destination.hasRoute<DashboardRoute>() -> NavSection.DASHBOARD
        entry.destination.hasRoute<ActivityRoute>() -> NavSection.DASHBOARD
        entry.destination.hasRoute<SearchRoute>() -> NavSection.SEARCH
        entry.destination.hasRoute<OrganizationRoute>() -> NavSection.ORGANIZATION
        entry.destination.hasRoute<AccessRoute>() -> NavSection.ACCESS
        else -> NavSection.SETTINGS
    }
}

private fun NavSection.route(): Any = when (this) {
    NavSection.PROPERTIES -> PropertiesRoute
    NavSection.LEASES -> LeasesRoute
    NavSection.TENANTS -> TenantsRoute()
    NavSection.RENTS -> RentsRoute()
    NavSection.DASHBOARD -> DashboardRoute
    NavSection.SEARCH -> SearchRoute
    NavSection.ORGANIZATION -> OrganizationRoute
    NavSection.ACCESS -> AccessRoute
    NavSection.SETTINGS -> SettingsRoute
}
