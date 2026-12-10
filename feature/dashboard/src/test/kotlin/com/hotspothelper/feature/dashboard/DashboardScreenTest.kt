package com.hotspothelper.feature.dashboard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val hotspot = HotspotState.On(
        iface = InterfaceName.parse("wlan1")!!,
        subnet = IpCidr.parse("192.168.43.0/24")!!,
        gateway = IpAddress.parse("192.168.43.1") as IpAddress.V4,
    )

    @Test
    fun startButtonsNeedTheHotspotAndReportTheMode() {
        var started: CaptureMode? = null
        compose.setContent {
            DashboardScreen(DashboardUiState(hotspot = hotspot), DashboardActions(onStart = { started = it }))
        }
        compose.onNodeWithTag(DashboardTags.START_BLOCKING).assertIsEnabled().performClick()
        assertEquals(CaptureMode.BLOCKING, started)
        compose.onNodeWithText("Hotspot is off").assertDoesNotExist()
    }

    @Test
    fun startIsDisabledWhileTheHotspotIsOff() {
        compose.setContent { DashboardScreen(DashboardUiState(hotspot = HotspotState.Off), DashboardActions()) }
        compose.onNodeWithTag(DashboardTags.START_PASSIVE).assertIsNotEnabled()
        compose.onNodeWithText("Hotspot is off").assertIsDisplayed()
    }

    @Test
    fun capturingShowsStopCountersAndClients() {
        var stopped = false
        val state = DashboardUiState(
            session = SessionState.Capturing(CaptureMode.PASSIVE, 4, "wlan1", 0),
            stats = CaptureStats(packets = 12_345, bytes = 3_500_000, droppedByKernel = 0, receivedByFilter = 12_345),
            hotspot = hotspot,
            clients = listOf(ClientRecord(4, "aa:bb:cc:dd:ee:01", "192.168.43.20", "Laptop", 0, 0)),
            nowMillis = 65_000,
        )
        compose.setContent { DashboardScreen(state, DashboardActions(onStop = { stopped = true })) }
        compose.onNodeWithText("Watching wlan1").assertIsDisplayed()
        compose.onNodeWithText("Running for 1:05").assertIsDisplayed()
        compose.onNodeWithText("Laptop").assertIsDisplayed()
        compose.onNodeWithTag(DashboardTags.START_PASSIVE).assertDoesNotExist()
        compose.onNodeWithTag(DashboardTags.STOP).performClick()
        assertEquals(true, stopped)
    }

    @Test
    fun errorsCanBeDismissed() {
        var dismissed = false
        compose.setContent {
            DashboardScreen(
                DashboardUiState(session = SessionState.Error("No root shell"), hotspot = hotspot),
                DashboardActions(onDismissError = { dismissed = true }),
            )
        }
        compose.onNodeWithTag(DashboardTags.ERROR).assertIsDisplayed()
        compose.onNodeWithText("Dismiss").performClick()
        assertEquals(true, dismissed)
    }
}
