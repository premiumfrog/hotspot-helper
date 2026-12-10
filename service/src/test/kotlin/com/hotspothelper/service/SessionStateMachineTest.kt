package com.hotspothelper.service

import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.service.state.SessionCommand
import com.hotspothelper.service.state.SessionEffect
import com.hotspothelper.service.state.SessionStateMachine
import com.hotspothelper.service.state.Transition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionStateMachineTest {
    private val starting = SessionState.Starting(CaptureMode.BLOCKING)
    private val capturing = SessionState.Capturing(CaptureMode.BLOCKING, 7, "wlan1", 1_000)
    private val stopping = SessionState.Stopping(StopReason.USER, CaptureMode.BLOCKING)
    private val error = SessionState.Error("boom")
    private val allStates = listOf(SessionState.Idle, starting, capturing, stopping, error)
    private val allCommands = listOf(
        SessionCommand.Start(CaptureMode.PASSIVE),
        SessionCommand.StartSucceeded(7, "wlan1", 1_000),
        SessionCommand.StartFailed("no root"),
        SessionCommand.Stop(StopReason.USER),
        SessionCommand.StopCompleted,
        SessionCommand.StopFailed("rules left"),
        SessionCommand.DismissError,
    )

    private fun reduce(state: SessionState, command: SessionCommand): Transition = SessionStateMachine.reduce(state, command)

    @Test
    fun `happy path runs Idle to Starting to Capturing to Stopping to Idle`() {
        val a = reduce(SessionState.Idle, SessionCommand.Start(CaptureMode.BLOCKING))
        assertEquals(starting, a.state)
        assertEquals(SessionEffect.BEGIN_START, a.effect)
        val b = reduce(a.state, SessionCommand.StartSucceeded(7, "wlan1", 1_000))
        assertEquals(capturing, b.state)
        val c = reduce(b.state, SessionCommand.Stop(StopReason.HOTSPOT_OFF))
        assertEquals(SessionState.Stopping(StopReason.HOTSPOT_OFF, CaptureMode.BLOCKING), c.state)
        assertEquals(SessionEffect.BEGIN_STOP, c.effect)
        assertEquals(SessionState.Idle, reduce(c.state, SessionCommand.StopCompleted).state)
    }

    @Test
    fun `stop during start cancels it and a late success is discarded`() {
        val stop = reduce(starting, SessionCommand.Stop(StopReason.USER))
        assertEquals(SessionState.Stopping(StopReason.START_CANCELLED, CaptureMode.BLOCKING), stop.state)
        assertEquals(SessionEffect.BEGIN_STOP, stop.effect)
        val late = reduce(stop.state, SessionCommand.StartSucceeded(7, "wlan1", 1_000))
        assertEquals(stop.state, late.state)
        assertEquals(SessionEffect.DISCARD_LATE_START, late.effect)
    }

    @Test
    fun `hotspot off and interface change while capturing both stop`() {
        listOf(StopReason.HOTSPOT_OFF, StopReason.INTERFACE_CHANGED, StopReason.LOW_STORAGE, StopReason.CAPTURE_ENDED).forEach { reason ->
            assertEquals(SessionState.Stopping(reason, CaptureMode.BLOCKING), reduce(capturing, SessionCommand.Stop(reason)).state)
        }
    }

    @Test
    fun `a second stop while stopping is ignored`() {
        val again = reduce(stopping, SessionCommand.Stop(StopReason.HOTSPOT_OFF))
        assertFalse(again.accepted)
        assertEquals(stopping, again.state)
    }

    @Test
    fun `failures land in Error and Error can be dismissed or retried`() {
        assertEquals(SessionState.Error("no root"), reduce(starting, SessionCommand.StartFailed("no root")).state)
        assertEquals(SessionState.Error("rules left"), reduce(stopping, SessionCommand.StopFailed("rules left")).state)
        assertEquals(SessionState.Idle, reduce(error, SessionCommand.DismissError).state)
        assertEquals(SessionState.Starting(CaptureMode.PASSIVE), reduce(error, SessionCommand.Start(CaptureMode.PASSIVE)).state)
    }

    @Test
    fun `start is refused while a session is starting, running or stopping`() {
        listOf(starting, capturing, stopping).forEach { state ->
            assertFalse(reduce(state, SessionCommand.Start(CaptureMode.PASSIVE)).accepted, "start from $state")
        }
    }

    // Every state and command pair either moves to a defined state or leaves the state unchanged and says so.
    @Test
    fun `every pair is total and rejected commands never change state`() {
        val acceptedPairs = mutableSetOf<Pair<String, String>>()
        allStates.forEach { state ->
            allCommands.forEach { command ->
                val t = reduce(state, command)
                if (t.accepted) {
                    acceptedPairs += state.javaClass.simpleName to command.javaClass.simpleName
                } else {
                    assertEquals(state, t.state)
                    assertEquals(SessionEffect.NONE, t.effect)
                }
            }
        }
        val expected = setOf(
            "Idle" to "Start",
            "Error" to "Start",
            "Starting" to "StartSucceeded",
            "Stopping" to "StartSucceeded",
            "Starting" to "StartFailed",
            "Starting" to "Stop",
            "Capturing" to "Stop",
            "Stopping" to "StopCompleted",
            "Stopping" to "StopFailed",
            "Error" to "DismissError",
        )
        assertEquals(expected, acceptedPairs)
        assertTrue(allStates.isNotEmpty())
    }
}
