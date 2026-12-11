package com.hotspothelper.service.notification

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.service.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

// Notifies once per device, ever: capture and the always-on watcher share the seen list. Own channel, so it can be muted alone.
@Singleton
class DeviceAlerts @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val manager = NotificationManagerCompat.from(context)

    // @param devices Map<String, String> - MAC to IP of devices a capture or the watcher has not stored before
    suspend fun notify(devices: Map<String, String>) {
        if (devices.isEmpty()) return
        // Marked even when alerts are off, so turning them on later does not replay old devices.
        val fresh = settings.markSeen(devices.keys)
        if (fresh.isEmpty() || !settings.current().newDeviceAlerts || !manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        for (mac in fresh) {
            val notification = NotificationCompat.Builder(context, CaptureNotifications.DEVICE_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_capture)
                .setContentTitle(context.getString(R.string.notif_new_device_title))
                .setContentText(context.getString(R.string.notif_new_device_text, mac, devices.getValue(mac)))
                .setAutoCancel(true)
                .setContentIntent(CaptureNotifications.openApp(context))
                .build()
            manager.notify(TAG, mac.hashCode(), notification)
        }
    }

    private companion object {
        const val TAG = "new_device"
    }
}
