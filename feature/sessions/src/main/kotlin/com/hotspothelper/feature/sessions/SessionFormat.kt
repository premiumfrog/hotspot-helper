package com.hotspothelper.feature.sessions

import com.hotspothelper.data.session.SessionSummary
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// Display helpers for the Sessions list.
internal object SessionFormat {
    private const val UNIT = 1024.0
    private val UNITS = listOf("B", "KB", "MB", "GB", "TB")

    fun bytes(value: Long): String {
        var size = value.toDouble()
        var index = 0
        while (size >= UNIT && index < UNITS.lastIndex) {
            size /= UNIT
            index++
        }
        return if (index == 0) "$value B" else String.format(Locale.getDefault(), "%.1f %s", size, UNITS[index])
    }

    fun count(value: Long): String = String.format(Locale.getDefault(), "%,d", value)

    fun dateRange(session: SessionSummary): String {
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val start = format.format(Date(session.startedAtMillis))
        val end = session.endedAtMillis ?: return "$start – now"
        val minutes = (end - session.startedAtMillis) / MILLIS_PER_MINUTE
        return "$start · $minutes min"
    }

    // Stop reasons are stored as enum names; show them as plain words.
    fun reason(stored: String): String = "Stopped: " + stored.lowercase(Locale.ROOT).replace('_', ' ')

    private const val MILLIS_PER_MINUTE = 60_000L
}
