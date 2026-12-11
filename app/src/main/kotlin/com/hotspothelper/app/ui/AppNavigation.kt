package com.hotspothelper.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hotspothelper.R
import com.hotspothelper.feature.dashboard.DashboardRoutes
import com.hotspothelper.feature.dashboard.dashboardScreens
import com.hotspothelper.feature.live.LiveRoutes
import com.hotspothelper.feature.live.liveScreens
import com.hotspothelper.feature.rules.rulesScreens
import com.hotspothelper.feature.sessions.sessionsScreens
import com.hotspothelper.feature.settings.SettingsRoutes
import com.hotspothelper.feature.settings.settingsScreens

// Title for routes outside the bottom bar; these also show a back arrow.
@StringRes
private fun nestedTitle(route: String?): Int? = when (route) {
    DashboardRoutes.SETUP -> R.string.title_setup
    DashboardRoutes.USAGE -> R.string.title_usage
    LiveRoutes.EVENT -> R.string.title_event
    SettingsRoutes.DIAGNOSTICS -> R.string.title_diagnostics
    else -> null
}

@Composable
fun AppRoot(navController: NavHostController = rememberNavController()) {
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    AppScaffold(
        route = route,
        onSelect = { target ->
            navController.navigate(target.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        },
        onBack = { navController.popBackStack() },
    ) { modifier ->
        NavHost(navController, startDestination = DashboardRoutes.DASHBOARD, modifier = modifier) {
            dashboardScreens(
                onOpenSetup = { navController.navigate(DashboardRoutes.SETUP) },
                onSetupDone = { navController.popBackStack() },
                onOpenUsage = { navController.navigate(DashboardRoutes.USAGE) },
            )
            liveScreens(onOpenEvent = { type, id -> navController.navigate(LiveRoutes.event(type, id)) })
            sessionsScreens()
            rulesScreens()
            settingsScreens(onOpenDiagnostics = { navController.navigate(SettingsRoutes.DIAGNOSTICS) })
        }
    }
}

// Top bar, bottom bar and content slot. Stateless so screenshot tests can draw it around any screen.
// @param route String? - current destination route
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    route: String?,
    onSelect: (TopLevel) -> Unit,
    onBack: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val nested = nestedTitle(route)
    val top = TopLevel.entries.firstOrNull { it.route == route }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(nested ?: top?.label ?: R.string.app_name)) },
                navigationIcon = {
                    if (nested != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (nested == null) {
                NavigationBar {
                    TopLevel.entries.forEach { item ->
                        NavigationBarItem(
                            selected = item == top,
                            onClick = { onSelect(item) },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(stringResource(item.label)) },
                        )
                    }
                }
            }
        },
    ) { padding -> content(Modifier.padding(padding)) }
}
