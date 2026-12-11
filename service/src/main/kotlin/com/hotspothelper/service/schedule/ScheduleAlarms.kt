package com.hotspothelper.service.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.data.rule.RuleRepository
import com.hotspothelper.service.ServiceSessionController
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

// Wakes the app when a scheduled rule's window opens and, if the hotspot is on and nothing is running,
// starts Watch and block. One alarm at a time: always the next opening across all enabled schedules.
@Singleton
class ScheduleAlarms @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rules: RuleRepository,
    private val hotspot: HotspotStateSource,
    private val controller: ServiceSessionController,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    // Keeps the alarm in step with rule edits for as long as the process lives.
    fun observe(scope: CoroutineScope) {
        scope.launch { rules.observeAll().collect { reschedule() } }
    }

    // Sets the alarm for the next opening, or cancels it when no enabled rule has a schedule.
    suspend fun reschedule() {
        val now = LocalDateTime.now()
        val next = rules.enabledSchedules().minOfOrNull { it.nextStart(now) }
        val intent = alarmIntent()
        if (next == null) {
            alarms.cancel(intent)
            return
        }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Only an exact alarm lets a background app start the foreground service; the inexact one still re-applies rules
        // in a running session, and Rules asks for the permission when a schedule is added.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    suspend fun onAlarm() {
        reschedule()
        val now = LocalDateTime.now()
        if (rules.enabledSchedules().none { it.isActive(now) }) return
        if (controller.state.value != SessionState.Idle) return
        val on = withTimeoutOrNull(HOTSPOT_WAIT_MS) { hotspot.state.first { it is HotspotState.On } }
        // Android may still refuse a background start (no exact alarm permission); the rules then wait for a manual start.
        if (on != null) runCatching { controller.start(CaptureMode.BLOCKING) }
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST,
        Intent(context, ScheduleReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val REQUEST = 20
        const val HOTSPOT_WAIT_MS = 5_000L
    }
}

// Receives the schedule alarm. Not exported: only this app's PendingIntent reaches it.
@AndroidEntryPoint
class ScheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var schedule: ScheduleAlarms

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        MainScope().launch {
            try {
                schedule.onAlarm()
            } finally {
                pending.finish()
            }
        }
    }
}
