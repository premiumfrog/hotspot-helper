package com.hotspothelper.service.watcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.service.schedule.ScheduleAlarms
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import javax.inject.Inject

// After a reboot: restarts the always-on watcher when switched on, and sets the next schedule alarm (alarms do not survive reboot).
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var schedule: ScheduleAlarms

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        MainScope().launch {
            try {
                if (settings.current().alwaysOnWatcher) WatcherService.start(context)
                schedule.reschedule()
            } finally {
                pending.finish()
            }
        }
    }
}
