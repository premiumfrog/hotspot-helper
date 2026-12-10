package com.hotspothelper.feature.settings

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

object SettingsRoutes {
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
}

fun NavGraphBuilder.settingsScreens(onOpenDiagnostics: () -> Unit) {
    composable(SettingsRoutes.SETTINGS) { SettingsRoute(onOpenDiagnostics = onOpenDiagnostics) }
    composable(SettingsRoutes.DIAGNOSTICS) { DiagnosticsRoute() }
}
