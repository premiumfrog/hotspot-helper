package com.hotspothelper.data.session

import androidx.room.withTransaction
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.data.db.HotspotDatabase
import com.hotspothelper.data.db.SessionEntity
import com.hotspothelper.data.db.SessionWithClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

// A session as listed on the Sessions screen.
// @param stopReason String? - StopReason name, or INTERRUPTED for a session closed after a crash
data class SessionSummary(
    val id: Long,
    val name: String?,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val iface: String,
    val subnet: String,
    val mode: CaptureMode,
    val packets: Long,
    val bytes: Long,
    val pcapFiles: Int,
    val sizeBytes: Long,
    val stopReason: String?,
    val clientCount: Int,
) {
    val isRunning: Boolean get() = endedAtMillis == null
    val displayName: String get() = name ?: "Session $id"
}

// Owns session rows and their capture directories, keeping the two in step.
@Singleton
class SessionRepository @Inject constructor(
    private val db: HotspotDatabase,
    private val files: SessionFiles,
) {
    private val dao get() = db.sessions()

    fun observeAll(): Flow<List<SessionSummary>> = dao.observeAll().map { rows -> rows.map { it.toSummary() } }

    suspend fun get(id: Long): SessionSummary? = dao.get(id)?.toSummary(clientCount = 0)

    // Creates the row first so the capture directory is named after a real id.
    // @param iface String - interface being captured
    // @param subnet String - hotspot subnet in CIDR form
    suspend fun create(iface: String, subnet: String, mode: CaptureMode, startedAtMillis: Long): Long {
        val id = dao.insert(
            SessionEntity(
                name = null,
                startedAtMillis = startedAtMillis,
                endedAtMillis = null,
                iface = iface,
                subnet = subnet,
                mode = mode.name,
            ),
        )
        withContext(Dispatchers.IO) { files.dir(id).mkdirs() }
        return id
    }

    suspend fun updateCounters(id: Long, packets: Long, bytes: Long, pcapFiles: Int) {
        val size = withContext(Dispatchers.IO) { files.sizeOf(id) }
        dao.updateCounters(id, packets, bytes, pcapFiles, size)
    }

    suspend fun finish(id: Long, endedAtMillis: Long, reason: StopReason) {
        val size = withContext(Dispatchers.IO) { files.sizeOf(id) }
        dao.updateSize(id, size)
        dao.finish(id, endedAtMillis, reason.name)
    }

    // Names are shown in the UI and used in export metadata, so control characters are stripped.
    // @param name String? - blank clears the name
    suspend fun rename(id: Long, name: String?) {
        val clean = name?.filterNot { it.isISOControl() }?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() }
        dao.rename(id, clean)
    }

    // Deletes rows then files. Refuses the running session so a capture never loses its directory.
    // @return Boolean - false when the session is running or unknown
    suspend fun delete(id: Long): Boolean {
        val session = dao.get(id) ?: return false
        if (session.endedAtMillis == null) return false
        db.withTransaction {
            val events = db.events()
            events.deleteDns(id)
            events.deleteHttp(id)
            events.deleteTls(id)
            events.deleteFlows(id)
            events.deleteClients(id)
            dao.delete(id)
        }
        withContext(Dispatchers.IO) { files.delete(id) }
        return true
    }

    // Startup repair: closes sessions a crash left open and removes directories with no row.
    // @param runningId Long? - session the service is capturing right now, never touched
    suspend fun reconcile(runningId: Long?) {
        dao.closeDangling(runningId ?: NO_SESSION)
        val known = dao.allOldestFirst().map { it.id }.toSet()
        withContext(Dispatchers.IO) {
            files.orphanIds(known).filter { it != runningId }.forEach(files::delete)
        }
    }

    suspend fun allOldestFirst(): List<SessionSummary> = dao.allOldestFirst().map { it.toSummary(clientCount = 0) }

    private companion object {
        const val MAX_NAME = 60
        const val NO_SESSION = -1L

        fun SessionWithClients.toSummary() = SessionSummary(
            id = id,
            name = name,
            startedAtMillis = startedAtMillis,
            endedAtMillis = endedAtMillis,
            iface = iface,
            subnet = subnet,
            mode = mode(mode),
            packets = packets,
            bytes = bytes,
            pcapFiles = pcapFiles,
            sizeBytes = sizeBytes,
            stopReason = stopReason,
            clientCount = clientCount,
        )

        fun SessionEntity.toSummary(clientCount: Int) = SessionSummary(
            id = id,
            name = name,
            startedAtMillis = startedAtMillis,
            endedAtMillis = endedAtMillis,
            iface = iface,
            subnet = subnet,
            mode = mode(mode),
            packets = packets,
            bytes = bytes,
            pcapFiles = pcapFiles,
            sizeBytes = sizeBytes,
            stopReason = stopReason,
            clientCount = clientCount,
        )

        fun mode(text: String) = CaptureMode.entries.firstOrNull { it.name == text } ?: CaptureMode.PASSIVE
    }
}
