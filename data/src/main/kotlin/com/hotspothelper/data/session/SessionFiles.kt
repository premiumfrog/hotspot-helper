package com.hotspothelper.data.session

import java.io.File

// Layout of capture files on disk: <root>/sessions/<sessionId>/capture-NNN.pcap.
// Only names matching the capture pattern are ever opened, listed for export or read for event detail.
// @param root File - app files directory
class SessionFiles(root: File) {
    val sessionsDir: File = File(root, "sessions")

    fun dir(sessionId: Long): File {
        require(sessionId > 0) { "bad session id" }
        return File(sessionsDir, sessionId.toString())
    }

    // Capture files of a session in rotation order.
    fun pcaps(sessionId: Long): List<File> =
        dir(sessionId).listFiles { f -> f.isFile && isCaptureFileName(f.name) }.orEmpty().sortedBy { it.name }

    fun sizeOf(sessionId: Long): Long = pcaps(sessionId).sumOf { it.length() }

    // Resolves an event's pcap reference, refusing anything that is not a capture file of that session.
    fun resolve(sessionId: Long, pcapFile: String): File? =
        if (isCaptureFileName(pcapFile)) File(dir(sessionId), pcapFile).takeIf { it.isFile } else null

    fun delete(sessionId: Long): Boolean = dir(sessionId).deleteRecursively()

    // Session directories with no database row, e.g. after a crash before the row was written.
    fun orphanIds(known: Set<Long>): List<Long> =
        sessionsDir.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { it.name.toLongOrNull() }.filter { it > 0 && it !in known }

    companion object {
        private val CAPTURE = Regex("capture-\\d{3,6}\\.pcap")

        fun isCaptureFileName(name: String): Boolean = CAPTURE.matches(name)
    }
}
