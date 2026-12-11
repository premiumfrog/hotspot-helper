package com.hotspothelper.service.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.text.format.Formatter
import android.widget.RemoteViews
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.service.R
import com.hotspothelper.service.notification.CaptureNotifications

// What the home screen widget shows.
// @param mode CaptureMode? - null when nothing is capturing
// @param iface String? - captured interface
// @param devices Int - devices seen this session
// @param bytes Long - data captured this session
data class WidgetModel(val mode: CaptureMode? = null, val iface: String? = null, val devices: Int = 0, val bytes: Long = 0) {
    companion object {
        // Only a running capture has numbers worth showing; every other state reads as idle.
        fun from(state: SessionState, stats: CaptureStats, devices: Int): WidgetModel =
            if (state is SessionState.Capturing) WidgetModel(state.mode, state.iface, devices, stats.bytes) else WidgetModel()
    }
}

// Plain RemoteViews widget: native, no extra library. HelperService pushes updates; tapping opens the app.
class HotspotWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context, last))
    }

    companion object {
        // Last model pushed by the service; a fresh process starts idle, which is also what it is.
        @Volatile private var last = WidgetModel()

        // @param model WidgetModel - what to show on every placed widget
        fun push(context: Context, model: WidgetModel) {
            last = model
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, HotspotWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context, model))
        }

        fun views(context: Context, model: WidgetModel): RemoteViews = RemoteViews(context.packageName, R.layout.widget_hotspot).apply {
            val mode = model.mode
            if (mode == null) {
                setTextViewText(R.id.widget_status, context.getString(R.string.widget_idle))
                setTextViewText(R.id.widget_numbers, context.getString(R.string.widget_idle_hint))
            } else {
                val label = context.getString(if (mode == CaptureMode.BLOCKING) R.string.mode_blocking else R.string.mode_passive)
                setTextViewText(R.id.widget_status, context.getString(R.string.widget_status, label, model.iface))
                val devices = context.resources.getQuantityString(R.plurals.widget_devices, model.devices, model.devices)
                setTextViewText(
                    R.id.widget_numbers,
                    context.getString(R.string.widget_numbers, devices, Formatter.formatShortFileSize(context, model.bytes)),
                )
            }
            CaptureNotifications.openApp(context)?.let { setOnClickPendingIntent(R.id.widget_root, it) }
        }
    }
}
