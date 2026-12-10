package com.hotspothelper.feature.rules

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

object RulesRoutes {
    const val RULES = "rules"
}

fun NavGraphBuilder.rulesScreens() {
    composable(RulesRoutes.RULES) { RulesRoute() }
}
