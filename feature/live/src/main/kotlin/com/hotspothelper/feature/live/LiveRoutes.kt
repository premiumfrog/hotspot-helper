package com.hotspothelper.feature.live

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.hotspothelper.core.model.event.EventType

object LiveRoutes {
    const val LIVE = "live"
    const val ARG_TYPE = "type"
    const val ARG_ID = "id"
    const val EVENT = "event/{$ARG_TYPE}/{$ARG_ID}"

    fun event(type: EventType, id: Long) = "event/${type.name}/$id"
}

fun NavGraphBuilder.liveScreens(onOpenEvent: (EventType, Long) -> Unit) {
    composable(LiveRoutes.LIVE) { LiveRoute(onOpenEvent = onOpenEvent) }
    composable(
        LiveRoutes.EVENT,
        arguments = listOf(
            navArgument(LiveRoutes.ARG_TYPE) { type = NavType.StringType },
            navArgument(LiveRoutes.ARG_ID) { type = NavType.StringType },
        ),
    ) { EventDetailRoute() }
}
