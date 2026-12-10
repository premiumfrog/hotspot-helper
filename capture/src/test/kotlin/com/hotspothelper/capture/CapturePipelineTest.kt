package com.hotspothelper.capture

import com.hotspothelper.parser.pcap.LinkType
import com.hotspothelper.parser.pcap.PcapFormat
import com.hotspothelper.parser.pcap.PcapRecord
import com.hotspothelper.parser.pcap.PcapStreamReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

class CapturePipelineTest {
    private fun record(
        i: Int,
        size: Int = 100,
    ) = PcapRecord(1_700_000_000_000_000L + i, size, ByteArray(size) { i.toByte() }, LinkType.ETHERNET)

    private fun stream(records: List<PcapRecord>, truncateBy: Int = 0): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        out.write(PcapFormat.encodeGlobalHeader(262_144, LinkType.ETHERNET))
        records.forEach { PcapFormat.writeRecord(out, it) }
        val bytes = out.toByteArray()
        return ByteArrayInputStream(bytes.copyOf(bytes.size - truncateBy))
    }

    @Test
    fun `every record reaches disk and refs point at it, across rotations`(
        @TempDir dir: File,
    ) {
        val records = (1..50).map { record(it) }
        val delivered = ArrayList<CapturedRecord>()
        val reader = PcapPipeReader(
            input = stream(records),
            openWriter = { RotatingPcapWriter(dir, rotationBytes = 1_000, snaplen = it.snaplen, linkType = it.linkType) },
            offer = {
                delivered += it
                true
            },
        )
        assertEquals(PipeEnd.EndOfStream, reader.run())
        assertEquals(50, delivered.size)
        assertTrue(reader.filesWritten > 1)
        // Each file is a standalone pcap, and the ref offset finds the exact record.
        val files = dir.listFiles()!!.sortedBy { it.name }
        assertEquals(reader.filesWritten, files.size)
        assertTrue(files.all { RotatingPcapWriter.isCaptureFileName(it.name) && it.length() <= 1_000 })
        val total = files.sumOf { f -> PcapStreamReader(f.inputStream()).let { r -> generateSequence { r.next() }.count() } }
        assertEquals(50, total)
        delivered.forEach { captured ->
            RandomAccessFile(File(dir, captured.ref.pcapFile), "r").use { raf ->
                raf.seek(captured.ref.byteOffset + PcapFormat.RECORD_HEADER_SIZE)
                val data = ByteArray(captured.record.data.size).also(raf::readFully)
                assertTrue(data.contentEquals(captured.record.data))
            }
        }
    }

    @Test
    fun `a full parser backlog drops only on the parser side`(
        @TempDir dir: File,
    ) {
        var accepted = 0
        val reader = PcapPipeReader(
            input = stream((1..20).map { record(it) }),
            openWriter = { RotatingPcapWriter(dir, 1_000_000, it.snaplen, it.linkType) },
            offer = { accepted < 5 && accepted++ >= 0 },
        )
        reader.run()
        assertEquals(20, reader.packets.get())
        assertEquals(15, reader.backlogDropped.get())
        assertEquals(20, PcapStreamReader(File(dir, "capture-001.pcap").inputStream()).let { r -> generateSequence { r.next() }.count() })
    }

    @Test
    fun `a stream cut mid-record fails without losing earlier records`(
        @TempDir dir: File,
    ) {
        val reader =
            PcapPipeReader(
                stream(
                    (1..3).map {
                        record(it)
                    },
                    truncateBy = 10,
                ),
                { RotatingPcapWriter(dir, 1_000_000, it.snaplen, it.linkType) },
                { true },
            )
        assertTrue(reader.run() is PipeEnd.Failed)
        assertEquals(2, reader.packets.get())
        assertEquals(2, PcapStreamReader(File(dir, "capture-001.pcap").inputStream()).let { r -> generateSequence { r.next() }.count() })
    }

    @Test
    fun `stderr statistics, banner and errors are recognised`() {
        val parser = TcpdumpStderrParser()
        parser.accept("tcpdump: listening on wlan1, link-type EN10MB (Ethernet), snapshot length 262144 bytes")
        assertTrue(parser.listening)
        assertTrue(parser.accept("1234 packets captured"))
        assertTrue(parser.accept("1300 packets received by filter"))
        assertTrue(parser.accept("7 packets dropped by kernel"))
        assertEquals(TcpdumpCounters(1234, 1300, 7, null), parser.counters)
        assertNull(parser.lastError)
        parser.accept("tcpdump: wlan9: No such device exists")
        assertEquals("wlan9: No such device exists", parser.lastError)
        assertTrue(!parser.accept("99999999999999999999999 packets captured"))
    }
}
