package com.hotspothelper.feature.sessions

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

object SessionsRoutes {
    const val SESSIONS = "sessions"
}

fun NavGraphBuilder.sessionsScreens() {
    composable(SessionsRoutes.SESSIONS) { SessionsRoute() }
}
