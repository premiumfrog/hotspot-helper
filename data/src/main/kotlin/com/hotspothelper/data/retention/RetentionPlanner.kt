package com.hotspothelper.data.retention

// What retention knows about one session.
data class RetentionCandidate(val id: Long, val startedAtMillis: Long, val sizeBytes: Long)

// Picks whole sessions to delete, oldest first, until both caps hold. Never picks the running session.
object RetentionPlanner {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    // @param sessions List<RetentionCandidate> - every stored session
    // @param nowMillis Long - current time
    // @param maxTotalBytes Long - total size cap
    // @param maxAgeDays Int - age cap
    // @param runningId Long? - session being captured, if any
    fun plan(sessions: List<RetentionCandidate>, nowMillis: Long, maxTotalBytes: Long, maxAgeDays: Int, runningId: Long?): List<Long> {
        val cutoff = nowMillis - maxAgeDays * DAY_MS
        val ordered = sessions.sortedWith(compareBy({ it.startedAtMillis }, { it.id }))
        var total = ordered.sumOf { it.sizeBytes }
        val doomed = ArrayList<Long>()
        for (session in ordered) {
            if (session.id == runningId) continue
            val tooOld = session.startedAtMillis < cutoff
            if (tooOld || total > maxTotalBytes) {
                doomed += session.id
                total -= session.sizeBytes
            }
        }
        return doomed
    }
}
