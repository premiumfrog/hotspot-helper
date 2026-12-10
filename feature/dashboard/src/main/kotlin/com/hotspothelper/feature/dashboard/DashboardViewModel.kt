package com.hotspothelper.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.model.port.SessionController
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.data.event.EventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

// Everything the Dashboard draws.
// @param nowMillis Long - clock tick for the elapsed timer
data class DashboardUiState(
    val session: SessionState = SessionState.Idle,
    val stats: CaptureStats = CaptureStats(),
    val hotspot: HotspotState = HotspotState.Off,
    val clients: List<ClientRecord> = emptyList(),
    val nowMillis: Long = 0,
) {
    val canStart: Boolean get() = hotspot is HotspotState.On && (session is SessionState.Idle || session is SessionState.Error)
    val isRunning: Boolean get() = session is SessionState.Capturing || session is SessionState.Starting
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val controller: SessionController,
    hotspot: HotspotStateSource,
    events: EventRepository,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val clients: Flow<List<ClientRecord>> = controller.state.flatMapLatest { state ->
        if (state is SessionState.Capturing) events.observeClients(state.sessionId) else flowOf(emptyList())
    }

    private val ticks = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(TICK_MS)
        }
    }

    val state: StateFlow<DashboardUiState> = combine(controller.state, controller.stats, hotspot.state, clients, ticks) {
        session,
        stats,
        hotspotState,
        clientList,
        now,
        ->
        DashboardUiState(session, stats, hotspotState, clientList, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DashboardUiState())

    fun start(mode: CaptureMode) = controller.start(mode)

    fun stop() = controller.stop()

    fun dismissError() = controller.dismissError()

    private companion object {
        const val TICK_MS = 1_000L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
