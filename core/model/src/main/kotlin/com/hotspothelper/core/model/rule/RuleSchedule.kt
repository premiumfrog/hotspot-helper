package com.hotspothelper.core.model.rule

import java.time.DayOfWeek
import java.time.LocalDateTime

// When a rule is in force: on the given days, from start to end. End before start runs past midnight,
// so Mon 22:00 to 07:00 covers Monday night into Tuesday morning. Start equal to end means the whole day.
// @param days Set<DayOfWeek> - days the window starts on; never empty
// @param startMinute Int - minutes after midnight, 0..1439
// @param endMinute Int - minutes after midnight, 0..1439
data class RuleSchedule(val days: Set<DayOfWeek>, val startMinute: Int, val endMinute: Int) {
    init {
        require(days.isNotEmpty()) { "a schedule needs at least one day" }
        require(startMinute in MINUTES && endMinute in MINUTES) { "times must be within one day" }
    }

    // @param now LocalDateTime - local wall clock
    fun isActive(now: LocalDateTime): Boolean {
        val minute = now.hour * MINUTES_PER_HOUR + now.minute
        val today = now.dayOfWeek
        return when {
            startMinute == endMinute -> today in days
            startMinute < endMinute -> today in days && minute in startMinute until endMinute
            else -> (today in days && minute >= startMinute) || (today.minus(1) in days && minute < endMinute)
        }
    }

    // Next moment the window opens, strictly after now; used to wake the app to start block mode.
    // @param now LocalDateTime - local wall clock
    fun nextStart(now: LocalDateTime): LocalDateTime {
        val base = now.toLocalDate().atStartOfDay().plusMinutes(startMinute.toLong())
        return (0L..DAYS_PER_WEEK).map { base.plusDays(it) }.first { it.isAfter(now) && it.dayOfWeek in days }
    }

    // Days as a bitmask, Monday = bit 0, for storage.
    val dayBits: Int get() = days.sumOf { 1 shl (it.value - 1) }

    companion object {
        private val MINUTES = 0 until 24 * 60
        private const val MINUTES_PER_HOUR = 60
        private const val DAYS_PER_WEEK = 7L

        // @return null for 0 (no schedule) or out-of-range stored values
        fun fromStorage(dayBits: Int, startMinute: Int, endMinute: Int): RuleSchedule? {
            val days = DayOfWeek.entries.filter { dayBits and (1 shl (it.value - 1)) != 0 }.toSet()
            if (days.isEmpty() || startMinute !in MINUTES || endMinute !in MINUTES) return null
            return RuleSchedule(days, startMinute, endMinute)
        }
    }
}
