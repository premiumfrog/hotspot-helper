package com.hotspothelper.service.watcher

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.shell.ShellCommand
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.service.notification.CaptureNotifications
import com.hotspothelper.service.notification.DeviceAlerts
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

// Always-on new device watcher, opt-in from Settings.
// Event-driven: a root `ip monitor neigh` on the hotspot interface reports each device as it joins, so nothing polls.
// Android keeps the foreground notification up for as long as the switch is on.
@AndroidEntryPoint
class WatcherService : Service() {
    @Inject lateinit var hotspot: HotspotStateSource

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var events: EventRepository

    @Inject lateinit var alerts: DeviceAlerts

    @Inject lateinit var notifications: CaptureNotifications

    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannels()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, CaptureNotifications.WATCHER_ID, notifications.watcher(), type)
        scope.launch { settings.settings.first { !it.alwaysOnWatcher }.let { stopSelf() } }
        scope.launch {
            hotspot.state.map { (it as? HotspotState.On)?.iface }.distinctUntilChanged().collectLatest { iface ->
                if (iface == null) return@collectLatest
                neighbors(iface).collect { (mac, ip) -> if (!events.macKnown(mac)) alerts.notify(mapOf(mac to ip)) }
            }
        }
    }

    // Watching only; restarting it never captures anything, so the system may bring it back.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ponytail: destroying the su client leaves `ip` alive until its next write fails; a pidfile kill would end it at once.
    private fun neighbors(iface: InterfaceName): Flow<Pair<String, String>> = callbackFlow {
        val command = "exec " + ShellCommand.of("ip", "monitor", "neigh", "dev", iface.value).render()
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        launch(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader().forEachLine { line -> NeighborLine.parse(line)?.let { trySend(it) } }
            } catch (_: IOException) {
                // Stream closed by destroy(); nothing to report.
            }
            channel.close()
        }
        awaitClose { process.destroy() }
    }

    companion object {
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WatcherService::class.java))
        }
    }
}
