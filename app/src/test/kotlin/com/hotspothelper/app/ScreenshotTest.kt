package com.hotspothelper.app

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.hotspothelper.app.ui.AppScaffold
import com.hotspothelper.app.ui.HotspotTheme
import com.hotspothelper.app.ui.RootNotice
import com.hotspothelper.app.ui.TopLevel
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.settings.ThemeChoice
import com.hotspothelper.feature.dashboard.DashboardActions
import com.hotspothelper.feature.dashboard.DashboardRoutes
import com.hotspothelper.feature.dashboard.DashboardScreen
import com.hotspothelper.feature.dashboard.UsageScreen
import com.hotspothelper.feature.live.EventDetailScreen
import com.hotspothelper.feature.live.LiveActions
import com.hotspothelper.feature.live.LiveRoutes
import com.hotspothelper.feature.live.LiveScreen
import com.hotspothelper.feature.rules.RulesActions
import com.hotspothelper.feature.rules.RulesScreen
import com.hotspothelper.feature.sessions.SessionsActions
import com.hotspothelper.feature.sessions.SessionsScreen
import com.hotspothelper.feature.settings.SettingsScreen
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Renders each main screen and the packet detail screen with sample data for the README.
// Captures are written only when recording (./gradlew :app:recordRoborazziDebug); a normal test run
// still composes every screen, which catches crashes in the stateless UI.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A plain Application: the real one starts root cleanup, which has no place in a UI test.
@Config(application = Application::class, qualifiers = "w411dp-h891dp-night-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dashboard() = shoot(TopLevel.DASHBOARD.route, "dashboard") {
        DashboardScreen(SampleData.dashboard, DashboardActions(), it)
    }

    // The dialog is its own window, so this captures the whole screen rather than the compose root.
    @Test
    fun rootNotice() {
        compose.setContent {
            HotspotTheme(ThemeChoice.DARK) {
                AppScaffold(route = TopLevel.DASHBOARD.route, onSelect = {}, onBack = {}) { modifier ->
                    Box { DashboardScreen(SampleData.dashboard, DashboardActions(), modifier) }
                }
                RootNotice(onDismiss = {})
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("../docs/screenshots/root-notice.png")
    }

    @Test
    fun usage() = shoot(DashboardRoutes.USAGE, "data-use") {
        UsageScreen(SampleData.usage, onPeriod = {}, modifier = it)
    }

    @Test
    fun live() = shoot(TopLevel.LIVE.route, "live") { modifier ->
        val older = flowOf(PagingData.empty<FeedItem>()).collectAsLazyPagingItems()
        LiveScreen(SampleData.live, older, LiveActions(), modifier)
    }

    @Test
    fun redLight() = shoot(TopLevel.LIVE.route, "red-light", ThemeChoice.RED_LIGHT) { modifier ->
        val older = flowOf(PagingData.empty<FeedItem>()).collectAsLazyPagingItems()
        LiveScreen(SampleData.live, older, LiveActions(), modifier)
    }

    @Test
    fun packet() = shoot(LiveRoutes.EVENT, "packet") {
        EventDetailScreen(SampleData.packet, onAddToBlocklist = {}, modifier = it)
    }

    @Test
    fun sessions() = shoot(TopLevel.SESSIONS.route, "sessions") {
        SessionsScreen(SampleData.sessions, SessionsActions(), it)
    }

    @Test
    fun rules() = shoot(TopLevel.RULES.route, "rules") {
        RulesScreen(SampleData.rules, RulesActions(), it)
    }

    @Test
    fun settings() = shoot(TopLevel.SETTINGS.route, "settings") {
        SettingsScreen(SampleData.settings, onEdit = {}, onOpenDiagnostics = {}, modifier = it)
    }

    // @param route String - destination whose title and bars the scaffold shows
    // @param name String - file name under docs/screenshots
    // @param theme ThemeChoice - fixed, so renders don't depend on the host's light/dark setting
    private fun shoot(
        route: String,
        name: String,
        theme: ThemeChoice = ThemeChoice.DARK,
        screen: @Composable (androidx.compose.ui.Modifier) -> Unit,
    ) {
        compose.setContent {
            HotspotTheme(theme) {
                AppScaffold(route = route, onSelect = {}, onBack = {}) { modifier -> Box { screen(modifier) } }
            }
        }
        compose.onRoot().captureRoboImage("../docs/screenshots/$name.png")
    }
}
