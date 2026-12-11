package com.hotspothelper.feature.dashboard

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

// Routes owned by this feature. The app's NavHost only calls these builders.
object DashboardRoutes {
    const val DASHBOARD = "dashboard"
    const val SETUP = "setup"
    const val USAGE = "usage"
}

fun NavGraphBuilder.dashboardScreens(onOpenSetup: () -> Unit, onSetupDone: () -> Unit, onOpenUsage: () -> Unit) {
    composable(DashboardRoutes.DASHBOARD) { DashboardRoute(onOpenSetup = onOpenSetup, onOpenUsage = onOpenUsage) }
    composable(DashboardRoutes.SETUP) { SetupRoute(onContinue = onSetupDone) }
    composable(DashboardRoutes.USAGE) { UsageRoute() }
}
