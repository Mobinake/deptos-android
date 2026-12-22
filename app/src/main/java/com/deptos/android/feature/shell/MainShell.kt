package com.deptos.android.feature.shell

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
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
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val routeMeta = resolveRouteMeta(currentEntry, initialSection = initialSection)
    val showBackArrow = shouldShowBackArrow(
        routeMeta = routeMeta,
        hasPreviousEntry = currentEntry != null && navController.previousBackStackEntry != null,
    )
    val selected = routeMeta.drawerSection
    val onHelp = currentEntry?.destination?.hasRoute<HelpRoute>() == true
    val inSearch = currentEntry?.destination?.hasRoute<SearchRoute>() == true

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp),
                ) {
                    DrawerHeader(user = user)
                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
                    sections.forEachIndexed { index, section ->
                        val previous = sections.getOrNull(index - 1)
                        if (previous != null && !previous.isAdministration && section.isAdministration) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        }
                        NavigationDrawerItem(
                            label = { Text(stringResource(section.labelRes)) },
                            icon = { section.NavIcon() },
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
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_help),
                                contentDescription = null,
                            )
                        },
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
            }
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(routeMeta.titleRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    navigationIcon = {
                        if (showBackArrow) {
                            IconButton(
                                onClick = {
                                    if (backDispatcher != null) {
                                        backDispatcher.onBackPressed()
                                    } else {
                                        navController.popBackStack()
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.nav_back),
                                )
                            }
                        } else {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(
                                    imageVector = Icons.Filled.Menu,
                                    contentDescription = stringResource(R.string.nav_open_menu),
                                )
                            }
                        }
                    },
                    actions = {
                        if (!onHelp) {
                            val helpLabel = stringResource(R.string.nav_help)
                            IconButton(
                                onClick = {
                                    navController.navigate(HelpRoute) { launchSingleTop = true }
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_help),
                                    contentDescription = helpLabel,
                                )
                            }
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
                if (routeMeta.showBottomBar) {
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
                                icon = { section.NavIcon() },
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
                enterTransition = { fadeIn(animationSpec = tween(180)) },
                exitTransition = { fadeOut(animationSpec = tween(150)) },
                popEnterTransition = { fadeIn(animationSpec = tween(180)) },
                popExitTransition = { fadeOut(animationSpec = tween(150)) },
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
                                    HelpStep.LEASE_TEMPLATE -> LeasesRoute()
                                    HelpStep.PROPERTY -> PropertiesRoute()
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

internal data class RouteMeta(
    @param:StringRes val titleRes: Int,
    val isSubRoute: Boolean,
    val showBottomBar: Boolean,
    val drawerSection: NavSection,
)

private val CORE_SECTIONS = listOf(
    NavSection.DASHBOARD,
    NavSection.RENTS,
    NavSection.TENANTS,
    NavSection.PROPERTIES,
)

@Composable
private fun DrawerHeader(user: UserAccount) {
    val displayName = user.fullName.ifBlank { user.email }
    val roleLabel = stringResource(
        if (user.isOwner) R.string.members_owner else R.string.members_collaborator,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_building),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (user.fullName.isNotBlank()) {
                Text(
                    text = user.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    text = roleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun NavSection.NavIcon() {
    when (this) {
        NavSection.DASHBOARD -> Icon(painterResource(R.drawable.ic_dashboard), contentDescription = null)
        NavSection.RENTS -> Icon(painterResource(R.drawable.ic_payments), contentDescription = null)
        NavSection.LEASES -> Icon(painterResource(R.drawable.ic_contract), contentDescription = null)
        NavSection.ORGANIZATION -> Icon(painterResource(R.drawable.ic_building), contentDescription = null)
        NavSection.PROPERTIES -> Icon(Icons.Outlined.Home, contentDescription = null)
        NavSection.TENANTS -> Icon(Icons.Outlined.Person, contentDescription = null)
        NavSection.SEARCH -> Icon(Icons.Outlined.Search, contentDescription = null)
        NavSection.ACCESS -> Icon(Icons.Outlined.Lock, contentDescription = null)
        NavSection.SETTINGS -> Icon(Icons.Outlined.Settings, contentDescription = null)
    }
}

internal fun shouldShowBackArrow(
    routeMeta: RouteMeta,
    hasPreviousEntry: Boolean,
): Boolean = routeMeta.isSubRoute && hasPreviousEntry

internal fun resolveRouteMeta(
    entry: NavBackStackEntry?,
    initialSection: NavSection = NavSection.PROPERTIES,
): RouteMeta = resolveRouteMeta(entry?.destination, initialSection = initialSection)

internal fun resolveRouteMeta(
    destination: NavDestination?,
    initialSection: NavSection = NavSection.PROPERTIES,
): RouteMeta {
    if (destination == null) {
        return RouteMeta(
            titleRes = initialSection.labelRes,
            isSubRoute = false,
            showBottomBar = initialSection in CORE_SECTIONS,
            drawerSection = initialSection,
        )
    }
    return when {
        destination.hasRoute<DashboardRoute>() -> RouteMeta(
            titleRes = NavSection.DASHBOARD.labelRes,
            isSubRoute = false,
            showBottomBar = true,
            drawerSection = NavSection.DASHBOARD,
        )
        destination.hasRoute<RentsRoute>() -> RouteMeta(
            titleRes = NavSection.RENTS.labelRes,
            isSubRoute = false,
            showBottomBar = true,
            drawerSection = NavSection.RENTS,
        )
        destination.hasRoute<TenantsRoute>() -> RouteMeta(
            titleRes = NavSection.TENANTS.labelRes,
            isSubRoute = false,
            showBottomBar = true,
            drawerSection = NavSection.TENANTS,
        )
        destination.hasRoute<PropertiesRoute>() -> RouteMeta(
            titleRes = NavSection.PROPERTIES.labelRes,
            isSubRoute = false,
            showBottomBar = true,
            drawerSection = NavSection.PROPERTIES,
        )
        destination.hasRoute<LeasesRoute>() -> RouteMeta(
            titleRes = NavSection.LEASES.labelRes,
            isSubRoute = false,
            showBottomBar = false,
            drawerSection = NavSection.LEASES,
        )
        destination.hasRoute<AccessRoute>() -> RouteMeta(
            titleRes = NavSection.ACCESS.labelRes,
            isSubRoute = false,
            showBottomBar = false,
            drawerSection = NavSection.ACCESS,
        )
        destination.hasRoute<SettingsRoute>() -> RouteMeta(
            titleRes = NavSection.SETTINGS.labelRes,
            isSubRoute = false,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        destination.hasRoute<ActivityRoute>() -> RouteMeta(
            titleRes = R.string.activity_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.DASHBOARD,
        )
        destination.hasRoute<SearchRoute>() -> RouteMeta(
            titleRes = R.string.nav_search,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SEARCH,
        )
        destination.hasRoute<OrganizationRoute>() -> RouteMeta(
            titleRes = R.string.nav_organization,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.ORGANIZATION,
        )
        destination.hasRoute<DocumentsRoute>() -> RouteMeta(
            titleRes = R.string.documents_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.TENANTS,
        )
        destination.hasRoute<TemplatesRoute>() -> RouteMeta(
            titleRes = R.string.templates_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        destination.hasRoute<EmailsRoute>() -> RouteMeta(
            titleRes = R.string.emails_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        destination.hasRoute<RemindersRoute>() -> RouteMeta(
            titleRes = R.string.reminders_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.DASHBOARD,
        )
        destination.hasRoute<PaymentMethodsRoute>() -> RouteMeta(
            titleRes = R.string.payment_methods_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        destination.hasRoute<InvoiceSeriesRoute>() -> RouteMeta(
            titleRes = R.string.invoice_series_title,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        destination.hasRoute<HelpRoute>() -> RouteMeta(
            titleRes = R.string.nav_help,
            isSubRoute = true,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
        else -> RouteMeta(
            titleRes = NavSection.SETTINGS.labelRes,
            isSubRoute = false,
            showBottomBar = false,
            drawerSection = NavSection.SETTINGS,
        )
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
