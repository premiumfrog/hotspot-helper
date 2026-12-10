package com.hotspothelper.capture

import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.parser.pcap.PcapFormat
import com.hotspothelper.parser.pcap.PcapRecord
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale

// Writes records into capture-NNN.pcap files, starting a new file (with its own global header) at the size limit.
// Every file opens on its own in Wireshark, and each record's (file, offset) is returned for event lookups.
// Not thread-safe: one reader thread owns it.
// @param directory File - session directory
// @param rotationBytes Long - size at which the next record starts a new file
// @param snaplen Int - snapshot length written into each global header
// @param linkType Int - link type written into each global header
class RotatingPcapWriter(
    private val directory: File,
    private val rotationBytes: Long,
    private val snaplen: Int,
    private val linkType: Int,
) : Closeable {
    private var out: OutputStream? = null
    private var index = -1
    private var fileName = ""
    private var position = 0L

    var filesWritten: Int = 0
        private set
    var totalBytes: Long = 0
        private set

    init {
        require(rotationBytes > PcapFormat.GLOBAL_HEADER_SIZE + PcapFormat.RECORD_HEADER_SIZE) { "rotation size too small" }
    }

    // Appends the record and returns where it starts.
    fun write(record: PcapRecord): PacketRef {
        val size = PcapFormat.RECORD_HEADER_SIZE + record.data.size
        if (out == null || (position > PcapFormat.GLOBAL_HEADER_SIZE && position + size > rotationBytes)) openNext()
        val stream = checkNotNull(out)
        val ref = PacketRef(fileName, position)
        PcapFormat.writeRecord(stream, record)
        position += size
        totalBytes += size
        return ref
    }

    fun flush() {
        out?.flush()
    }

    override fun close() {
        out?.let { stream ->
            runCatching { stream.flush() }
            stream.close()
        }
        out = null
    }

    private fun openNext() {
        close()
        index++
        fileName = fileNameFor(index)
        directory.mkdirs()
        val stream = BufferedOutputStream(FileOutputStream(File(directory, fileName)), BUFFER_BYTES)
        val header = PcapFormat.encodeGlobalHeader(snaplen, linkType)
        stream.write(header)
        out = stream
        position = header.size.toLong()
        totalBytes += header.size
        filesWritten++
    }

    companion object {
        private const val BUFFER_BYTES = 256 * 1024
        private val NAME = Regex("capture-(\\d{3,})\\.pcap")

        // capture-000.pcap, capture-001.pcap, ... as the plan lays out
        fun fileNameFor(index: Int): String = String.format(Locale.ROOT, "capture-%03d.pcap", index)

        // True for names this writer produces; export and event lookups accept nothing else.
        fun isCaptureFileName(name: String): Boolean = NAME.matches(name)
    }
}
