package com.hotspothelper.app.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.hotspothelper.R
import com.hotspothelper.feature.dashboard.DashboardRoutes
import com.hotspothelper.feature.live.LiveRoutes
import com.hotspothelper.feature.rules.RulesRoutes
import com.hotspothelper.feature.sessions.SessionsRoutes
import com.hotspothelper.feature.settings.SettingsRoutes

// The five bottom-bar destinations.
enum class TopLevel(
    val route: String,
    @StringRes val label: Int,
    val icon: ImageVector,
) {
    DASHBOARD(DashboardRoutes.DASHBOARD, R.string.nav_dashboard, Icons.Outlined.Dashboard),
    LIVE(LiveRoutes.LIVE, R.string.nav_live, Icons.AutoMirrored.Outlined.List),
    SESSIONS(SessionsRoutes.SESSIONS, R.string.nav_sessions, Icons.Outlined.History),
    RULES(RulesRoutes.RULES, R.string.nav_rules, Icons.Outlined.Block),
    SETTINGS(SettingsRoutes.SETTINGS, R.string.nav_settings, Icons.Outlined.Settings),
}
