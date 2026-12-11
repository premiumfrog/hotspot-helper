package com.hotspothelper.service.watcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hotspothelper.data.settings.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import javax.inject.Inject

// Restarts the always-on watcher after a reboot, only when the user switched it on.
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        MainScope().launch {
            try {
                if (settings.current().alwaysOnWatcher) WatcherService.start(context)
            } finally {
                pending.finish()
            }
        }
    }
}
