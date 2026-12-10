package com.hotspothelper.service

import android.content.Context
import androidx.core.content.ContextCompat
import com.hotspothelper.core.model.port.SessionController
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

// The UI's handle on capture. Start goes through the foreground service so the process is protected
// before any work begins; stop goes straight to the coordinator, which works even if the service is gone.
@Singleton
class ServiceSessionController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val coordinator: SessionCoordinator,
) : SessionController {
    override val state: StateFlow<SessionState> get() = coordinator.state
    override val stats: StateFlow<CaptureStats> get() = coordinator.stats

    override fun start(mode: CaptureMode) {
        ContextCompat.startForegroundService(context, HelperService.startIntent(context, mode))
    }

    override fun stop() {
        coordinator.stop(StopReason.USER)
    }

    override fun dismissError() {
        coordinator.dismissError()
    }
}
