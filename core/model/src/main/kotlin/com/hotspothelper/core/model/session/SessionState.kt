package com.hotspothelper.core.model.session

// Capture mode for one session.
enum class CaptureMode { PASSIVE, BLOCKING }

// Why a session is stopping; shown to the user and stored with the session.
enum class StopReason { USER, HOTSPOT_OFF, INTERFACE_CHANGED, LOW_STORAGE, CAPTURE_ENDED, START_CANCELLED }

// Service state machine states: Idle -> Starting -> Capturing -> Stopping -> Idle, plus Error.
// HelperService owns every transition; the UI only observes this.
sealed interface SessionState {
    data object Idle : SessionState

    data class Starting(val mode: CaptureMode) : SessionState

    // @param sessionId Long - Room id of the running session
    // @param iface String - interface being captured
    // @param startedAtMillis Long - wall clock start
    data class Capturing(
        val mode: CaptureMode,
        val sessionId: Long,
        val iface: String,
        val startedAtMillis: Long,
    ) : SessionState

    // @param reason StopReason - what triggered the stop
    // @param mode CaptureMode? - mode being torn down, null when stopping a start that never captured
    data class Stopping(val reason: StopReason, val mode: CaptureMode?) : SessionState

    data class Error(val reason: String) : SessionState
}

// Live counters for the running capture.
// @param droppedByKernel Long? - tcpdump's kernel drop count, null until tcpdump reports it
// @param parserBacklogDropped Long - records written to pcap but skipped by the parser under load
data class CaptureStats(
    val packets: Long = 0,
    val bytes: Long = 0,
    val droppedByKernel: Long? = null,
    val receivedByFilter: Long? = null,
    val parserBacklogDropped: Long = 0,
    val malformedPackets: Long = 0,
    val pcapFiles: Int = 0,
) {
    // Kernel drop ratio in percent, null until tcpdump reports counts.
    val dropPercent: Double?
        get() {
            val dropped = droppedByKernel ?: return null
            val total = (receivedByFilter ?: packets) + dropped
            return if (total <= 0) 0.0 else dropped * 100.0 / total
        }
}
