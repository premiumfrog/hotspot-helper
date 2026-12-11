package com.hotspothelper.data

import com.hotspothelper.data.export.PcapMerger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcapMergerTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun keepsOneHeaderAndEveryWholeRecord() {
        val a = capture("a.pcap", record(1, 10), record(2, 20))
        val b = capture("b.pcap", record(3, 30))
        val out = ByteArrayOutputStream()

        assertEquals(3L, PcapMerger.write(listOf(a, b), out))
        assertArrayEquals(header() + record(1, 10) + record(2, 20) + record(3, 30), out.toByteArray())
    }

    @Test
    fun dropsACutOffRecordSoLaterFilesStayAligned() {
        val whole = record(1, 10)
        val cut = record(2, 40).copyOf(RECORD_HEADER + 5)
        val a = capture("a.pcap", whole, cut)
        val b = capture("b.pcap", record(3, 30))
        val out = ByteArrayOutputStream()

        assertEquals(2L, PcapMerger.write(listOf(a, b), out))
        assertArrayEquals(header() + whole + record(3, 30), out.toByteArray())
    }

    @Test(expected = IOException::class)
    fun refusesFilesWithDifferentSettings() {
        val a = capture("a.pcap", record(1, 10))
        val b = temp.newFile("b.pcap").apply { writeBytes(header(snaplen = 256) + record(2, 10)) }
        PcapMerger.write(listOf(a, b), ByteArrayOutputStream())
    }

    @Test(expected = IOException::class)
    fun refusesSomethingThatIsNotPcap() {
        val junk = temp.newFile("x.pcap").apply { writeBytes(ByteArray(40) { 7 }) }
        PcapMerger.write(listOf(junk), ByteArrayOutputStream())
    }

    private fun capture(name: String, vararg records: ByteArray): File =
        temp.newFile(name).apply { writeBytes(records.fold(header()) { acc, r -> acc + r }) }

    private fun header(snaplen: Int = 262_144): ByteArray = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(0xa1b2c3d4.toInt()).putShort(2).putShort(4).putInt(0).putInt(0).putInt(snaplen).putInt(1).array()

    private fun record(seconds: Int, size: Int): ByteArray = ByteBuffer.allocate(RECORD_HEADER + size).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(seconds).putInt(0).putInt(size).putInt(size).put(ByteArray(size) { it.toByte() }).array()

    private companion object {
        const val RECORD_HEADER = 16
    }
}
