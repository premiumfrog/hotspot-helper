package com.hotspothelper.service.notification

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.service.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

// Notifies once per device the app has never stored before. Own channel, so it can be muted alone.
@Singleton
class DeviceAlerts @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val manager = NotificationManagerCompat.from(context)

    // @param devices List<ClientRecord> - devices first seen in the batch just stored
    suspend fun notify(devices: List<ClientRecord>) {
        if (devices.isEmpty() || !settings.current().newDeviceAlerts || !manager.areNotificationsEnabled()) return
        devices.forEach { device ->
            val notification = NotificationCompat.Builder(context, CaptureNotifications.DEVICE_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_capture)
                .setContentTitle(context.getString(R.string.notif_new_device_title))
                .setContentText(context.getString(R.string.notif_new_device_text, device.mac, device.ip))
                .setAutoCancel(true)
                .setContentIntent(CaptureNotifications.openApp(context))
                .build()
            runCatching { manager.notify(TAG, device.mac.hashCode(), notification) }
        }
    }

    private companion object {
        const val TAG = "new_device"
    }
}
