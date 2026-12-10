package com.hotspothelper.service

import com.hotspothelper.blocking.BlockModeController
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.data.session.SessionRepository
import javax.inject.Inject
import javax.inject.Singleton

// Runs once at app start, before any session: undoes block mode left behind by a crash, then repairs session rows.
@Singleton
class StartupReconciler @Inject constructor(
    private val block: BlockModeController,
    private val sessions: SessionRepository,
    private val coordinator: SessionCoordinator,
) {
    // @return Boolean - true when leftover block-mode rules were removed
    suspend fun run(): Boolean {
        val running = coordinator.state.value
        // Normally Idle at process start; never touch rules that a live session in this process owns.
        if (running !is SessionState.Idle) return false
        val cleaned = runCatching { block.reconcile() }.getOrDefault(false)
        runCatching { sessions.reconcile(runningId = null) }
        return cleaned
    }
}
