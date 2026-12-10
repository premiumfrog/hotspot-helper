package com.hotspothelper.data

import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.data.diagnostics.FlowDirectionReport
import com.hotspothelper.data.export.ExportContent
import com.hotspothelper.data.export.ExportSession
import com.hotspothelper.data.export.ExportWriter
import com.hotspothelper.data.retention.RetentionCandidate
import com.hotspothelper.data.retention.RetentionPlanner
import com.hotspothelper.data.rule.HostsFileParser
import com.hotspothelper.data.session.PcapRecordReader
import com.hotspothelper.data.session.SessionFiles
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

class DataLogicTest {
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `retention deletes oldest whole sessions until under the size cap`() {
        val sessions = listOf(
            RetentionCandidate(1, 100, 600),
            RetentionCandidate(2, 200, 600),
            RetentionCandidate(3, 300, 600),
        )
        assertEquals(listOf(1L), RetentionPlanner.plan(sessions, 400, maxTotalBytes = 1_200, maxAgeDays = 30, runningId = null))
        assertEquals(listOf(1L, 2L), RetentionPlanner.plan(sessions, 400, maxTotalBytes = 700, maxAgeDays = 30, runningId = null))
    }

    @Test
    fun `retention never deletes the running session`() {
        val sessions = listOf(RetentionCandidate(1, 0, 5_000), RetentionCandidate(2, day * 40, 10))
        // Session 1 is too old and too big, but it is running, so only the other one can go.
        val doomed = RetentionPlanner.plan(sessions, day * 41, maxTotalBytes = 100, maxAgeDays = 30, runningId = 1)
        assertEquals(listOf(2L), doomed)
    }

    @Test
    fun `retention deletes sessions past the age cap`() {
        val sessions = listOf(RetentionCandidate(1, 0, 1), RetentionCandidate(2, day * 35, 1))
        assertEquals(listOf(1L), RetentionPlanner.plan(sessions, day * 40, maxTotalBytes = 1_000, maxAgeDays = 30, runningId = null))
    }

    @Test
    fun `hosts parser accepts hosts and plain formats and skips junk`() {
        val text = """
            # comment
            0.0.0.0 ads.example.com tracker.example.com
            127.0.0.1 localhost
            plain.example.org
            10.0.0.1 not-a-sink.example.com
            0.0.0.0 bad_name!
            ADS.example.com
        """.trimIndent()
        val result = HostsFileParser.parse(text.lineSequence())
        assertEquals(listOf("ads.example.com", "tracker.example.com", "plain.example.org"), result.domains.map { it.value })
        assertEquals(2, result.invalidLines)
        assertFalse(result.truncated)
    }

    @Test
    fun `hosts parser caps the number of entries`() {
        val lines = generateSequence(0) { it + 1 }.map { "host$it.example.com" }.take(HostsFileParser.MAX_ENTRIES + 10)
        val result = HostsFileParser.parse(lines)
        assertEquals(HostsFileParser.MAX_ENTRIES, result.domains.size)
        assertTrue(result.truncated)
    }

    @Test
    fun `flow direction report flags one-way flows`() {
        fun flow(up: Long, down: Long) = FlowRecord(1, Transport.TCP, "a", 1, "b", 2, null, up, down, 0, 0, 0, 0)
        val report = FlowDirectionReport.from(listOf(flow(20, 15), flow(30, 0), flow(100, 1), flow(3, 0)))
        assertEquals(3, report.checkedFlows)
        assertEquals(1, report.bothDirections)
        assertTrue(report.offloadSuspected)
        assertNull(FlowDirectionReport.from(emptyList()).oneWayRatio)
    }

    @Test
    fun `pcap record reader returns bytes and rejects bad offsets`(
        @TempDir dir: File,
    ) {
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        val file = File(dir, "capture-000.pcap")
        val record = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(0).putInt(5).putInt(5).array()
        file.writeBytes(ByteArray(24) + record + payload)
        assertArrayEquals(payload, PcapRecordReader.readAt(file, 24))
        assertNull(PcapRecordReader.readAt(file, 0))
        assertNull(PcapRecordReader.readAt(file, 30))
        val huge = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(0).putInt(Int.MAX_VALUE).putInt(0).array()
        file.writeBytes(ByteArray(24) + huge)
        assertNull(PcapRecordReader.readAt(file, 24))
    }

    @Test
    fun `session files only resolve capture files of that session`(
        @TempDir dir: File,
    ) {
        val files = SessionFiles(dir)
        files.dir(7).mkdirs()
        File(files.dir(7), "capture-000.pcap").writeText("x")
        File(files.dir(7), "notes.txt").writeText("x")
        File(files.sessionsDir, "99").mkdirs()
        assertEquals(listOf("capture-000.pcap"), files.pcaps(7).map { it.name })
        assertNull(files.resolve(7, "../7/notes.txt"))
        assertNull(files.resolve(7, "notes.txt"))
        assertEquals(listOf(99L), files.orphanIds(setOf(7)))
    }

    @Test
    fun `export zip holds pcaps, json and defused csv`(
        @TempDir dir: File,
    ) {
        val pcap = File(dir, "capture-000.pcap").apply { writeBytes(byteArrayOf(9, 9)) }
        val dns = DnsEvent(
            id = 1,
            sessionId = 3,
            tsMicros = 1_700_000_000_000_000,
            clientIp = "192.168.43.2",
            serverIp = "8.8.8.8",
            transport = Transport.UDP,
            qname = "=cmd|calc,\"x\"",
            qtype = 1,
            rcode = 0,
            answers = listOf("1.2.3.4"),
            latencyMs = 12,
            blocked = false,
            ref = PacketRef("capture-000.pcap", 24),
        )
        val session = ExportSession(3, "Lab \"test\" ", 1_700_000_000_000, null, "wlan1", "192.168.43.0/24", "PASSIVE")
        val out = ByteArrayOutputStream()
        ExportWriter.write(out, ExportContent(session, listOf(pcap), listOf(dns), emptyList(), emptyList()))

        val entries = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes().toString(Charsets.UTF_8) }
        }
        assertEquals(listOf("pcap/capture-000.pcap", "events.json", "dns.csv"), entries.keys.toList())
        val csvRow = entries.getValue("dns.csv").lines()[1]
        assertTrue(csvRow.contains("\"'=cmd|calc,\"\"x\"\"\""), csvRow)
        val json = entries.getValue("events.json")
        assertTrue(json.contains("\\u2028"), json)
        assertTrue(json.contains("Lab \\\"test\\\""), json)
        assertTrue(ExportWriter.fileName(session).matches(Regex("hotspot-helper-session-3-[0-9T-]+Z?\\.zip")))
    }
}
