package com.hotspothelper.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.port.DiagnosticsProbe
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.model.port.OffloadStatus
import com.hotspothelper.core.model.port.SessionController
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.data.diagnostics.FlowDirectionReport
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.session.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// Facts that explain missing or partial traffic.
// @param flowSessionName String? - session the flow-direction check ran on
data class DiagnosticsUiState(
    val hotspot: HotspotState = HotspotState.Off,
    val stats: CaptureStats = CaptureStats(),
    val offload: OffloadStatus? = null,
    val flowReport: FlowDirectionReport? = null,
    val flowSessionName: String? = null,
)

private data class Checks(val offload: OffloadStatus? = null, val report: FlowDirectionReport? = null, val sessionName: String? = null)

// Read-only: nothing here changes system state.
@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    controller: SessionController,
    hotspot: HotspotStateSource,
    private val probe: DiagnosticsProbe,
    private val sessions: SessionRepository,
    private val events: EventRepository,
) : ViewModel() {
    private val checks = MutableStateFlow(Checks())

    val state: StateFlow<DiagnosticsUiState> = combine(hotspot.state, controller.stats, checks) { hs, stats, c ->
        DiagnosticsUiState(hs, stats, c.offload, c.report, c.sessionName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DiagnosticsUiState())

    init {
        refresh()
    }

    // Re-reads the offload flag and re-checks the newest session's flows.
    fun refresh() {
        viewModelScope.launch {
            val offload = runCatching { probe.readOffloadStatus() }.getOrElse { OffloadStatus(null, it.message ?: "read failed") }
            val latest = sessions.observeAll().first().firstOrNull()
            val report = latest?.let { FlowDirectionReport.from(events.flows(it.id)) }
            checks.value = Checks(offload, report, latest?.displayName)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
