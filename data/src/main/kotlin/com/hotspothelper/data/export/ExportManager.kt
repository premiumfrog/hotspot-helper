package com.hotspothelper.data.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.session.SessionFiles
import com.hotspothelper.data.session.SessionRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

// What an export file holds.
// ZIP has every capture file plus events; PCAP is the captures joined into one file for Wireshark.
enum class ExportFormat(val mime: String, val extension: String) {
    ZIP("application/zip", "zip"),
    PCAP("application/vnd.tcpdump.pcap", "pcap"),
}

// A finished export ready to hand to the share sheet.
data class PreparedExport(val file: File, val uri: Uri, val fileName: String)

// Builds session export zips. Exports only leave the phone when the user picks a destination.
@Singleton
class ExportManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionRepository,
    private val events: EventRepository,
    private val files: SessionFiles,
) {
    // Writes to a destination the user chose through the system file picker.
    // @param out OutputStream - SAF stream; closed by the caller
    suspend fun writeTo(sessionId: Long, out: OutputStream, format: ExportFormat = ExportFormat.ZIP) {
        when (format) {
            ExportFormat.ZIP -> {
                val content = load(sessionId)
                withContext(Dispatchers.IO) { ExportWriter.write(out, content) }
            }
            ExportFormat.PCAP -> withContext(Dispatchers.IO) { PcapMerger.write(files.pcaps(sessionId), out) }
        }
    }

    // Writes into the app cache and returns a content URI scoped to that one file for the share sheet.
    suspend fun prepareShare(sessionId: Long): PreparedExport {
        val content = load(sessionId)
        val name = ExportWriter.fileName(content.session)
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
            dir.listFiles().orEmpty().forEach { it.delete() }
            File(dir, name).also { target -> target.outputStream().use { ExportWriter.write(it, content) } }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file)
        return PreparedExport(file, uri, name)
    }

    fun suggestedName(session: ExportSession, format: ExportFormat = ExportFormat.ZIP): String =
        ExportWriter.fileName(session).removeSuffix(".zip") + ".${format.extension}"

    private suspend fun load(sessionId: Long): ExportContent {
        val summary = sessions.get(sessionId) ?: throw IOException("Session $sessionId no longer exists")
        val session = ExportSession(
            id = summary.id,
            name = summary.name,
            startedAtMillis = summary.startedAtMillis,
            endedAtMillis = summary.endedAtMillis,
            iface = summary.iface,
            subnet = summary.subnet,
            mode = summary.mode.name,
        )
        return ExportContent(
            session = session,
            pcaps = withContext(Dispatchers.IO) { files.pcaps(sessionId) },
            dns = events.dnsForSession(sessionId),
            http = events.httpForSession(sessionId),
            tls = events.tlsForSession(sessionId),
        )
    }

    private companion object {
        const val EXPORT_DIR = "exports"
        const val AUTHORITY_SUFFIX = ".exports"
    }
}
