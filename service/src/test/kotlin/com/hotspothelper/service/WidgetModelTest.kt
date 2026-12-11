package com.hotspothelper.service

import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.service.widget.WidgetModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WidgetModelTest {
    private val stats = CaptureStats(packets = 10, bytes = 4_096)

    @Test
    fun onlyACaptureShowsNumbers() {
        val capturing = SessionState.Capturing(CaptureMode.BLOCKING, sessionId = 7, iface = "wlan1", startedAtMillis = 0)
        assertEquals(WidgetModel(CaptureMode.BLOCKING, "wlan1", 3, 4_096), WidgetModel.from(capturing, stats, 3))
        assertEquals(WidgetModel(), WidgetModel.from(SessionState.Idle, stats, 3))
        assertEquals(WidgetModel(), WidgetModel.from(SessionState.Starting(CaptureMode.PASSIVE), stats, 0))
        assertEquals(WidgetModel(), WidgetModel.from(SessionState.Stopping(StopReason.USER, CaptureMode.PASSIVE), stats, 3))
        assertEquals(WidgetModel(), WidgetModel.from(SessionState.Error("boom"), stats, 3))
    }
}
