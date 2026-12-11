package com.hotspothelper.service.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.service.HelperService
import com.hotspothelper.service.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

// Builds the ongoing capture notification with its Stop action, and the one-off error notification.
@Singleton
class CaptureNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannels() {
        val system = context.getSystemService(NotificationManager::class.java)
        system.createNotificationChannel(
            NotificationChannel(CAPTURE_CHANNEL, context.getString(R.string.channel_capture), NotificationManager.IMPORTANCE_LOW),
        )
        system.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT),
        )
        system.createNotificationChannel(
            NotificationChannel(DEVICE_CHANNEL, context.getString(R.string.channel_devices), NotificationManager.IMPORTANCE_DEFAULT),
        )
        system.createNotificationChannel(
            NotificationChannel(WATCHER_CHANNEL, context.getString(R.string.channel_watcher), NotificationManager.IMPORTANCE_MIN),
        )
    }

    // The always-on watcher's foreground notification. Minimum importance, so it stays out of the status bar.
    fun watcher(): Notification = NotificationCompat.Builder(context, WATCHER_CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_capture)
        .setContentTitle(context.getString(R.string.notif_watcher_title))
        .setContentText(context.getString(R.string.notif_watcher_text))
        .setOngoing(true)
        .setContentIntent(openApp(context))
        .build()

    // @param state SessionState - Starting, Capturing or Stopping
    fun ongoing(state: SessionState, stats: CaptureStats): Notification {
        val text = when (state) {
            is SessionState.Starting -> context.getString(R.string.notif_starting)
            is SessionState.Capturing -> context.getString(
                R.string.notif_capturing,
                modeLabel(state.mode),
                state.iface,
                String.format(Locale.getDefault(), "%,d", stats.packets),
            )
            is SessionState.Stopping -> context.getString(R.string.notif_stopping)
            else -> ""
        }
        return NotificationCompat.Builder(context, CAPTURE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_capture)
            .setContentTitle(context.getString(R.string.notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))
            .apply {
                if (state is SessionState.Capturing || state is SessionState.Starting) {
                    addAction(0, context.getString(R.string.notif_stop), stopIntent())
                }
            }
            .build()
    }

    // Posts only when the user granted POST_NOTIFICATIONS; the error also shows on the Dashboard.
    fun showError(reason: String) {
        if (!manager.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_capture)
            .setContentTitle(context.getString(R.string.notif_error_title))
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        runCatching { manager.notify(ERROR_ID, notification) }
    }

    fun update(notification: Notification) {
        if (manager.areNotificationsEnabled()) runCatching { manager.notify(ONGOING_ID, notification) }
    }

    private fun modeLabel(mode: CaptureMode) =
        context.getString(if (mode == CaptureMode.BLOCKING) R.string.mode_blocking else R.string.mode_passive)

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        context,
        STOP_REQUEST,
        HelperService.stopIntent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        // Resolved through the package manager so :service never depends on :app.
        fun openApp(context: Context): PendingIntent? =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                PendingIntent.getActivity(context, OPEN_REQUEST, launch, PendingIntent.FLAG_IMMUTABLE)
            }

        const val ONGOING_ID = 1
        private const val ERROR_ID = 2
        private const val STOP_REQUEST = 10
        private const val OPEN_REQUEST = 11
        private const val CAPTURE_CHANNEL = "capture"
        private const val ALERT_CHANNEL = "alerts"
        const val DEVICE_CHANNEL = "devices"
        const val WATCHER_ID = 3
        private const val WATCHER_CHANNEL = "watcher"
    }
}
