package com.hotspothelper.feature.dashboard

import java.util.Locale

// Display helpers for counters on the Dashboard.
internal object Format {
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

    // @param millis Long - elapsed time
    fun duration(millis: Long): String {
        val total = (millis / 1_000).coerceAtLeast(0)
        val hours = total / 3_600
        val minutes = total % 3_600 / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }
}
