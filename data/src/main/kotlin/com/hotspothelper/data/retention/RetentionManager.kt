package com.hotspothelper.data.retention

import com.hotspothelper.data.session.SessionRepository
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.data.storage.StorageGuard
import javax.inject.Inject
import javax.inject.Singleton

// Applies the retention caps: whole sessions, oldest first, never the running one.
@Singleton
class RetentionManager @Inject constructor(
    private val sessions: SessionRepository,
    private val settings: SettingsRepository,
) {
    // @param runningId Long? - session being captured, if any
    // @param nowMillis Long - current time
    // @return List<Long> - ids that were deleted
    suspend fun enforce(runningId: Long?, nowMillis: Long = System.currentTimeMillis()): List<Long> {
        val config = settings.current()
        val candidates = sessions.allOldestFirst().map { RetentionCandidate(it.id, it.startedAtMillis, it.sizeBytes) }
        val doomed = RetentionPlanner.plan(
            sessions = candidates,
            nowMillis = nowMillis,
            maxTotalBytes = config.retentionTotalMb * StorageGuard.BYTES_PER_MB,
            maxAgeDays = config.retentionDays,
            runningId = runningId,
        )
        return doomed.filter { sessions.delete(it) }
    }
}
