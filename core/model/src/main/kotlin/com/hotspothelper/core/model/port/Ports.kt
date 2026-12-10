package com.hotspothelper.core.model.port

import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

// UI-facing control of the capture service.
// Features may not depend on :service, so the contract lives here and :service implements it.
interface SessionController {
    val state: StateFlow<SessionState>
    val stats: StateFlow<CaptureStats>

    // Sends a start intent to the service; the service decides whether it is allowed.
    fun start(mode: CaptureMode)

    fun stop()

    // Clears an Error state back to Idle.
    fun dismissError()
}

// Current hotspot detection result.
interface HotspotStateSource {
    val state: StateFlow<HotspotState>

    // Re-runs interface detection, e.g. after the user changes the override.
    fun refresh()
}

// Live events from the running session, in parse order, delivered in small batches.
interface LiveEventSource {
    val events: Flow<List<FeedItem>>
}

// Result of one environment check on the Setup screen.
sealed interface CheckResult {
    data class Ok(val detail: String) : CheckResult

    // @param remedy String - what the user can do about it
    data class Failed(val message: String, val remedy: String) : CheckResult
}

data class EnvironmentReport(
    val privilegedShell: CheckResult,
    val tcpdump: CheckResult,
    val hotspot: CheckResult,
) {
    val canCapture: Boolean get() = privilegedShell is CheckResult.Ok && tcpdump is CheckResult.Ok && hotspot is CheckResult.Ok
}

// Runs the Setup screen checks.
interface EnvironmentChecker {
    suspend fun check(): EnvironmentReport
}

// The phone's `tether_offload_disabled` value: null when the key is unset.
data class OffloadStatus(val offloadDisabled: Boolean?, val readError: String? = null)

// Reads system state for the Diagnostics page without changing anything.
interface DiagnosticsProbe {
    suspend fun readOffloadStatus(): OffloadStatus
}
