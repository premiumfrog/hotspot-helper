package com.hotspothelper.capture

import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.parser.pcap.PcapGlobalHeader
import com.hotspothelper.parser.pcap.PcapRecord
import com.hotspothelper.parser.pcap.PcapStreamReader
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

// One packet as written to disk, ready for the parser.
data class CapturedRecord(val record: PcapRecord, val ref: PacketRef)

// Why the pipe stopped producing records.
sealed interface PipeEnd {
    // tcpdump closed its output (it exited or was stopped).
    data object EndOfStream : PipeEnd

    // The stream was corrupt or unreadable.
    data class Failed(val message: String) : PipeEnd
}

// Reads tcpdump's pcap stream, writes every record to disk first, then offers it to the parser.
// Disk always gets every packet; when the parser falls behind, records are dropped from the parser side
// only and counted, so capture never blocks on analysis.
// @param input InputStream - tcpdump stdout
// @param openWriter (PcapGlobalHeader) -> RotatingPcapWriter - creates the writer once the link type is known
// @param offer (CapturedRecord) -> Boolean - non-blocking hand-off to the parser; false when full
class PcapPipeReader(
    private val input: InputStream,
    private val openWriter: (PcapGlobalHeader) -> RotatingPcapWriter,
    private val offer: (CapturedRecord) -> Boolean,
) {
    private val lock = Any()
    private var writer: RotatingPcapWriter? = null

    val packets = AtomicLong()
    val bytes = AtomicLong()
    val backlogDropped = AtomicLong()

    @Volatile
    var filesWritten: Int = 0
        private set

    // Blocks until the stream ends; call on a dedicated thread.
    fun run(): PipeEnd {
        val reader = PcapStreamReader(input)
        return try {
            val header = reader.readHeader()
            synchronized(lock) { writer = openWriter(header) }
            while (true) {
                val record = reader.next() ?: break
                val ref = synchronized(lock) {
                    val w = checkNotNull(writer)
                    w.write(record).also { filesWritten = w.filesWritten }
                }
                packets.incrementAndGet()
                bytes.addAndGet(record.originalLength.toLong())
                if (!offer(CapturedRecord(record, ref))) backlogDropped.incrementAndGet()
            }
            PipeEnd.EndOfStream
        } catch (e: IOException) {
            PipeEnd.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            close()
        }
    }

    // Pushes buffered bytes to disk so event detail can read recent packets; safe from any thread.
    fun flush() {
        synchronized(lock) { runCatching { writer?.flush() } }
    }

    private fun close() {
        synchronized(lock) {
            runCatching { writer?.close() }
            writer = null
        }
    }
}
