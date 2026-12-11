package com.hotspothelper.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.service.notification.CaptureNotifications
import com.hotspothelper.service.notification.DeviceAlerts
import com.hotspothelper.service.widget.HotspotWidget
import com.hotspothelper.service.widget.WidgetModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

// Foreground service that keeps the process alive while a session runs.
// It holds no session logic: it forwards intents to SessionCoordinator and mirrors its state in the notification.
@AndroidEntryPoint
class HelperService : Service() {
    @Inject lateinit var coordinator: SessionCoordinator

    @Inject lateinit var notifications: CaptureNotifications

    @Inject lateinit var deviceAlerts: DeviceAlerts

    @Inject lateinit var events: EventRepository

    private val scope = MainScope()
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannels()
        scope.launch {
            // Skip the Idle the coordinator is in before this service's own start command is handled.
            combine(coordinator.state, coordinator.stats) { state, stats -> state to stats }
                .dropWhile { (state, _) -> state is SessionState.Idle }
                .collect { (state, stats) -> render(state, stats) }
        }
        scope.launch { coordinator.newDevices.collect { devices -> deviceAlerts.notify(devices.associate { it.mac to it.ip }) } }
        scope.launch { updateWidget() }
    }

    // Pushes to the home screen widget at most every 30 seconds; conflate keeps only the newest while waiting.
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun updateWidget() {
        val devices = coordinator.state.flatMapLatest { state ->
            if (state is SessionState.Capturing) events.observeClients(state.sessionId).map { it.size } else flowOf(0)
        }
        combine(coordinator.state, coordinator.stats, devices, WidgetModel::from)
            .distinctUntilChanged()
            .conflate()
            .collect { model ->
                HotspotWidget.push(this, model)
                delay(WIDGET_INTERVAL_MS)
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                goForeground()
                val mode = CaptureMode.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_MODE) }
                if (mode == null || !coordinator.start(mode)) stopIfIdle()
            }
            ACTION_STOP -> {
                coordinator.stop(StopReason.USER)
                stopIfIdle()
            }
            else -> stopIfIdle()
        }
        // The system must not restart capture on its own; a restart without the user would capture without consent.
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // Destroyed while capturing (e.g. killed from settings): stop cleanly rather than leave rules behind.
        coordinator.stop(StopReason.USER)
        scope.cancel()
        super.onDestroy()
    }

    private fun render(state: SessionState, stats: CaptureStats) {
        when (state) {
            SessionState.Idle -> finish()
            is SessionState.Error -> {
                notifications.showError(state.reason)
                finish()
            }
            else -> if (foreground) notifications.update(notifications.ongoing(state, stats)) else goForeground()
        }
    }

    private fun goForeground() {
        val notification = notifications.ongoing(coordinator.state.value, coordinator.stats.value)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, CaptureNotifications.ONGOING_ID, notification, type)
        foreground = true
    }

    private fun stopIfIdle() {
        val state = coordinator.state.value
        if (state is SessionState.Idle || state is SessionState.Error) finish()
    }

    private fun finish() {
        // The throttled updater may be mid-wait, so show the stop at once.
        HotspotWidget.push(this, WidgetModel())
        if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    companion object {
        private const val ACTION_START = "com.hotspothelper.action.START"
        private const val ACTION_STOP = "com.hotspothelper.action.STOP"
        private const val EXTRA_MODE = "mode"
        private const val WIDGET_INTERVAL_MS = 30_000L

        fun startIntent(context: Context, mode: CaptureMode): Intent =
            Intent(context, HelperService::class.java).setAction(ACTION_START).putExtra(EXTRA_MODE, mode.name)

        fun stopIntent(context: Context): Intent = Intent(context, HelperService::class.java).setAction(ACTION_STOP)
    }
}
