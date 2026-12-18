package com.deptos.android.feature.shell

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.deptos.android.R
import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.navigation.NavSection
import com.deptos.android.domain.navigation.startSection
import com.deptos.android.domain.navigation.visibleSections
import com.deptos.android.feature.access.AccessScreen
import com.deptos.android.feature.activity.ActivityScreen
import com.deptos.android.feature.billing.InvoiceSeriesScreen
import com.deptos.android.feature.billing.PaymentMethodsScreen
import com.deptos.android.feature.dashboard.DashboardScreen
import com.deptos.android.feature.documents.DocumentsScreen
import com.deptos.android.feature.emails.EmailsScreen
import com.deptos.android.feature.help.HelpScreen
import com.deptos.android.feature.help.HelpStep
import com.deptos.android.feature.leases.LeasesScreen
import com.deptos.android.feature.organization.OrganizationScreen
import com.deptos.android.feature.properties.PropertiesScreen
import com.deptos.android.feature.reminders.RemindersScreen
import com.deptos.android.feature.rents.RentsScreen
import com.deptos.android.feature.search.SearchScreen
import com.deptos.android.feature.tenants.TenantsScreen
import com.deptos.android.feature.settings.SettingsScreen
import com.deptos.android.feature.templates.TemplatesScreen
import com.deptos.android.ui.ForbiddenScreen
import com.deptos.android.ui.LocalAppSnackbar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(user: UserAccount) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(user.id) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val sections = remember(user) { visibleSections(user) }
    val initialSection = remember(user) { startSection(user) }
    val coreSections = remember(user) { CORE_SECTIONS.filter { it.isVisibleFor(user) } }
    val currentEntry by navController.currentBackStackEntryAsState()
    val selected = currentEntry.currentSection()
    val onHelp = currentEntry?.destination?.hasRoute<HelpRoute>() == true
    val onReminders = currentEntry?.destination?.hasRoute<RemindersRoute>() == true
    val titleRes = when {
        onHelp -> R.string.nav_help
        onReminders -> R.string.reminders_title
        else -> selected.labelRes
    }
    val inSearch = currentEntry?.destination?.hasRoute<SearchRoute>() == true

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = user.fullName.ifBlank { user.email },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(24.dp),
                )
                sections.forEachIndexed { index, section ->
                    val previous = sections.getOrNull(index - 1)
                    if (previous != null && !previous.isAdministration && section.isAdministration) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    }
                    NavigationDrawerItem(
                        label = { Text(stringResource(section.labelRes)) },
                        icon = { Icon(section.icon(), contentDescription = null) },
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
            snackbarHost = { SnackbarHost(snackbarHostState) },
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
                        if (user.hasPermission(Permissions.REALM_VIEW) && !inSearch) {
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
            bottomBar = {
                if (selected in CORE_SECTIONS) {
                    NavigationBar {
                        coreSections.forEach { section ->
                            NavigationBarItem(
                                selected = section == selected,
                                onClick = {
                                    navController.navigate(section.route()) {
                                        popUpTo(navController.graph.startDestinationId) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(section.icon(), contentDescription = null) },
                                label = { Text(stringResource(section.labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            CompositionLocalProvider(LocalAppSnackbar provides snackbarHostState) {
            NavHost(
                navController = navController,
                startDestination = initialSection.route(),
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
                            onOpenDocuments = if (user.hasPermission(Permissions.DOCUMENT_VIEW)) {
                                { tenantServerId, tenantName ->
                                    navController.navigate(
                                        DocumentsRoute(tenantServerId = tenantServerId, tenantName = tenantName),
                                    ) { launchSingleTop = true }
                                }
                            } else {
                                null
                            },
                            onOpenLeases = if (user.hasPermission(Permissions.LEASE_VIEW)) {
                                {
                                    navController.navigate(LeasesRoute()) {
                                        launchSingleTop = true
                                    }
                                }
                            } else {
                                null
                            },
                            onOpenEmails = if (user.hasPermission(Permissions.DOCUMENT_VIEW)) {
                                { tenantServerId, tenantName ->
                                    navController.navigate(
                                        EmailsRoute(tenantId = tenantServerId, tenantName = tenantName),
                                    ) { launchSingleTop = true }
                                }
                            } else {
                                null
                            },
                            onOpenProperties = if (user.hasPermission(Permissions.PROPERTY_VIEW)) {
                                {
                                    navController.navigate(PropertiesRoute()) {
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
                        RentsScreen(
                            onOpenTenant = if (user.hasPermission(Permissions.TENANT_VIEW)) {
                                { tenantServerId ->
                                    navController.navigate(TenantsRoute(openServerId = tenantServerId)) {
                                        launchSingleTop = true
                                    }
                                }
                            } else {
                                null
                            },
                            onOpenProperty = if (user.hasPermission(Permissions.PROPERTY_VIEW)) {
                                { propertyServerId ->
                                    navController.navigate(PropertiesRoute(openServerId = propertyServerId)) {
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
                            onOpenReminders = if (user.hasPermission(Permissions.RENT_VIEW)) {
                                {
                                    navController.navigate(RemindersRoute) { launchSingleTop = true }
                                }
                            } else {
                                null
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
                            onOpenProperty = { localId, serverId ->
                                navController.navigate(
                                    PropertiesRoute(openLocalId = localId, openServerId = serverId),
                                ) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenLease = { localId, serverId ->
                                navController.navigate(
                                    LeasesRoute(openLocalId = localId, openServerId = serverId),
                                ) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenTenant = { localId, serverId ->
                                navController.navigate(
                                    TenantsRoute(openLocalId = localId, openServerId = serverId),
                                ) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<OrganizationRoute> {
                    if (user.hasPermission(Permissions.REALM_MANAGE)) {
                        OrganizationScreen(onBack = { navController.popBackStack() })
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
                        onOpenTemplates = { navController.navigate(TemplatesRoute) { launchSingleTop = true } },
                        onOpenEmails = { navController.navigate(EmailsRoute()) { launchSingleTop = true } },
                        onOpenPaymentMethods = {
                            navController.navigate(PaymentMethodsRoute) { launchSingleTop = true }
                        },
                        onOpenInvoiceSeries = { navController.navigate(InvoiceSeriesRoute) { launchSingleTop = true } },
                    )
                }
                composable<PaymentMethodsRoute> {
                    if (user.hasPermission(Permissions.REALM_MANAGE)) {
                        PaymentMethodsScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<InvoiceSeriesRoute> {
                    if (user.hasPermission(Permissions.REALM_MANAGE)) {
                        InvoiceSeriesScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<DocumentsRoute> { backStackEntry ->
                    if (user.hasPermission(Permissions.DOCUMENT_VIEW)) {
                        val route = backStackEntry.toRoute<DocumentsRoute>()
                        DocumentsScreen(
                            tenantServerId = route.tenantServerId,
                            tenantName = route.tenantName,
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<TemplatesRoute> {
                    if (user.hasPermission(Permissions.DOCUMENT_VIEW)) {
                        TemplatesScreen()
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<EmailsRoute> { backStackEntry ->
                    if (user.hasPermission(Permissions.DOCUMENT_VIEW)) {
                        val route = backStackEntry.toRoute<EmailsRoute>()
                        EmailsScreen(
                            tenantId = route.tenantId,
                            tenantName = route.tenantName,
                        )
                    } else {
                        ForbiddenScreen()
                    }
                }
                composable<HelpRoute> {
                    HelpScreen()
                }
                composable<RemindersRoute> {
                    if (user.hasPermission(Permissions.RENT_VIEW)) {
                        RemindersScreen(
                            onOpenTenant = if (user.hasPermission(Permissions.TENANT_VIEW)) {
                                { tenantServerId ->
                                    navController.navigate(TenantsRoute(openServerId = tenantServerId)) {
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
            }
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }
}

private val CORE_SECTIONS = listOf(
    NavSection.DASHBOARD,
    NavSection.RENTS,
    NavSection.TENANTS,
    NavSection.PROPERTIES,
)

private fun NavSection.icon(): ImageVector = when (this) {
    NavSection.PROPERTIES -> Icons.Outlined.Home
    NavSection.LEASES -> Icons.AutoMirrored.Outlined.List
    NavSection.TENANTS -> Icons.Outlined.Person
    NavSection.RENTS -> Icons.Outlined.CheckCircle
    NavSection.DASHBOARD -> Icons.Outlined.DateRange
    NavSection.SEARCH -> Icons.Outlined.Search
    NavSection.ORGANIZATION -> Icons.Outlined.Build
    NavSection.ACCESS -> Icons.Outlined.Lock
    NavSection.SETTINGS -> Icons.Outlined.Settings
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
        entry.destination.hasRoute<DocumentsRoute>() -> NavSection.TENANTS
        entry.destination.hasRoute<TemplatesRoute>() -> NavSection.SETTINGS
        entry.destination.hasRoute<EmailsRoute>() -> NavSection.SETTINGS
        entry.destination.hasRoute<RemindersRoute>() -> NavSection.DASHBOARD
        entry.destination.hasRoute<PaymentMethodsRoute>() -> NavSection.SETTINGS
        entry.destination.hasRoute<InvoiceSeriesRoute>() -> NavSection.SETTINGS
        else -> NavSection.SETTINGS
    }
}

private fun NavSection.route(): Any = when (this) {
    NavSection.PROPERTIES -> PropertiesRoute()
    NavSection.LEASES -> LeasesRoute()
    NavSection.TENANTS -> TenantsRoute()
    NavSection.RENTS -> RentsRoute()
    NavSection.DASHBOARD -> DashboardRoute
    NavSection.SEARCH -> SearchRoute
    NavSection.ORGANIZATION -> OrganizationRoute
    NavSection.ACCESS -> AccessRoute
    NavSection.SETTINGS -> SettingsRoute
}
