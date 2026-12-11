package com.hotspothelper.core.model.rule

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.LocalDateTime

class RuleScheduleTest {
    // Mon 2026-12-07 is a Monday.
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, day, hour, minute)

    @Test
    fun overnightWindowsRunPastMidnightIntoTheNextDay() {
        val nights = RuleSchedule(setOf(MONDAY, FRIDAY), 22 * 60, 7 * 60)
        assertFalse(nights.isActive(at(7, 21, 59)))
        assertTrue(nights.isActive(at(7, 22)))
        assertTrue(nights.isActive(at(8, 6, 59)), "Tuesday morning belongs to Monday night")
        assertFalse(nights.isActive(at(8, 7)))
        assertFalse(nights.isActive(at(8, 22)), "Tuesday is not a scheduled day")
        assertTrue(nights.isActive(at(12, 3)), "Saturday morning belongs to Friday night")
    }

    @Test
    fun sameDayAndWholeDayWindows() {
        val evening = RuleSchedule(setOf(SATURDAY), 18 * 60, 20 * 60)
        assertTrue(evening.isActive(at(12, 19)))
        assertFalse(evening.isActive(at(12, 20)))
        assertTrue(RuleSchedule(setOf(MONDAY), 0, 0).isActive(at(7, 13)))
    }

    @Test
    fun nextStartSkipsToTheNextScheduledDay() {
        val nights = RuleSchedule(setOf(MONDAY, FRIDAY), 22 * 60, 7 * 60)
        assertEquals(at(7, 22), nights.nextStart(at(7, 9)))
        assertEquals(at(11, 22), nights.nextStart(at(7, 22)), "strictly after now")
        assertEquals(at(14, 22), nights.nextStart(at(11, 23)), "wraps to next Monday")
    }

    @Test
    fun storageRoundTripsAndRejectsBadValues() {
        val nights = RuleSchedule(setOf(MONDAY, FRIDAY), 22 * 60, 7 * 60)
        assertEquals(nights, RuleSchedule.fromStorage(nights.dayBits, nights.startMinute, nights.endMinute))
        assertNull(RuleSchedule.fromStorage(0, 0, 0))
        assertNull(RuleSchedule.fromStorage(1, 24 * 60, 0))
    }

    @Test
    fun deviceRulesNeedARealMac() {
        fun check(mac: String) = RuleValidator.validate(BlockRule(1, RuleKind.DEVICE, mac, "192.168.43.57", true, 0))
        assertEquals(
            RuleValidation.Valid(
                ValidatedRule.Device(1, "3c:22:fb:45:10:7e", com.hotspothelper.core.model.net.IpAddress.parse("192.168.43.57")),
            ),
            check("3C-22-FB-45-10-7E"),
        )
        assertTrue(check("ff:ff:ff:ff:ff:ff") is RuleValidation.Invalid)
        assertTrue(check("3c:22:fb:45:10:7e; reboot") is RuleValidation.Invalid)
    }
}
