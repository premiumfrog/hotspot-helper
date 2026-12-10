package com.hotspothelper.service.state

import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason

// Inputs to the session state machine. Only the coordinator feeds these in.
sealed interface SessionCommand {
    data class Start(val mode: CaptureMode) : SessionCommand

    data class StartSucceeded(val sessionId: Long, val iface: String, val startedAtMillis: Long) : SessionCommand

    data class StartFailed(val reason: String) : SessionCommand

    data class Stop(val reason: StopReason) : SessionCommand

    data object StopCompleted : SessionCommand

    data class StopFailed(val reason: String) : SessionCommand

    data object DismissError : SessionCommand
}

// What the coordinator must do after a transition.
enum class SessionEffect {
    // Begin the start sequence for the new Starting state.
    BEGIN_START,

    // Tear down whatever is running or half started.
    BEGIN_STOP,

    // A start finished after a stop was requested; tear the new session down at once.
    DISCARD_LATE_START,
    NONE,
}

// @param accepted Boolean - false when the command does not apply in the current state; state is unchanged then
data class Transition(val state: SessionState, val effect: SessionEffect, val accepted: Boolean = true)

// Pure transition function for Idle -> Starting -> Capturing -> Stopping -> Idle, plus Error.
// Kept free of Android and coroutines so every path, including races, is unit tested.
object SessionStateMachine {
    // @param state SessionState - current state
    // @param command SessionCommand - event to apply
    fun reduce(state: SessionState, command: SessionCommand): Transition = when (command) {
        is SessionCommand.Start -> onStart(state, command.mode)
        is SessionCommand.StartSucceeded -> onStartSucceeded(state, command)
        is SessionCommand.StartFailed ->
            if (state is SessionState.Starting) Transition(SessionState.Error(command.reason), SessionEffect.NONE) else ignored(state)
        is SessionCommand.Stop -> onStop(state, command.reason)
        SessionCommand.StopCompleted ->
            if (state is SessionState.Stopping) Transition(SessionState.Idle, SessionEffect.NONE) else ignored(state)
        is SessionCommand.StopFailed ->
            if (state is SessionState.Stopping) Transition(SessionState.Error(command.reason), SessionEffect.NONE) else ignored(state)
        SessionCommand.DismissError ->
            if (state is SessionState.Error) Transition(SessionState.Idle, SessionEffect.NONE) else ignored(state)
    }

    // A start is allowed from Idle and from Error, so the user can retry without dismissing first.
    private fun onStart(state: SessionState, mode: CaptureMode): Transition = when (state) {
        SessionState.Idle, is SessionState.Error -> Transition(SessionState.Starting(mode), SessionEffect.BEGIN_START)
        else -> ignored(state)
    }

    private fun onStartSucceeded(state: SessionState, command: SessionCommand.StartSucceeded): Transition = when (state) {
        is SessionState.Starting -> Transition(
            SessionState.Capturing(state.mode, command.sessionId, command.iface, command.startedAtMillis),
            SessionEffect.NONE,
        )
        // The user stopped while the start was in flight: keep stopping and discard what just started.
        is SessionState.Stopping -> Transition(state, SessionEffect.DISCARD_LATE_START)
        else -> ignored(state)
    }

    private fun onStop(state: SessionState, reason: StopReason): Transition = when (state) {
        is SessionState.Starting -> Transition(SessionState.Stopping(StopReason.START_CANCELLED, state.mode), SessionEffect.BEGIN_STOP)
        is SessionState.Capturing -> Transition(SessionState.Stopping(reason, state.mode), SessionEffect.BEGIN_STOP)
        else -> ignored(state)
    }

    private fun ignored(state: SessionState) = Transition(state, SessionEffect.NONE, accepted = false)
}
