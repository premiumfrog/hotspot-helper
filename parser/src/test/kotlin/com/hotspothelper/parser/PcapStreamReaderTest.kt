package com.hotspothelper.parser

import com.hotspothelper.parser.fixtures.PcapBuilder
import com.hotspothelper.parser.pcap.LinkType
import com.hotspothelper.parser.pcap.PcapFormatException
import com.hotspothelper.parser.pcap.PcapStreamReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer

class PcapStreamReaderTest {
    @Test
    fun `round trips records written by the encoder`() {
        val records = listOf(
            PcapBuilder.record(ByteArray(60) { it.toByte() }, 1_700_000_000_123_456),
            PcapBuilder.record(ByteArray(1500) { 7 }, 1_700_000_001_000_001, snaplen = 256),
        )
        val reader = PcapStreamReader(ByteArrayInputStream(PcapBuilder.pcapFile(records)))
        assertEquals(LinkType.ETHERNET, reader.readHeader().linkType)
        assertEquals(records[0], reader.next())
        val second = reader.next()!!
        assertEquals(records[1], second)
        assertTrue(second.truncated)
        assertNull(reader.next())
    }

    @Test
    fun `reads big endian nanosecond files`() {
        val header = ByteBuffer.allocate(24).putInt(0xA1B23C4D.toInt()).putShort(2).putShort(4).putInt(0).putInt(0)
            .putInt(65535).putInt(LinkType.RAW).array()
        val record = ByteBuffer.allocate(20).putInt(10).putInt(5_000_000).putInt(4).putInt(4).putInt(0x45000014).array()
        val reader = PcapStreamReader(ByteArrayInputStream(header + record))
        val r = reader.next()!!
        assertEquals(10_005_000L, r.tsMicros)
        assertEquals(LinkType.RAW, r.linkType)
    }

    @Test
    fun `rejects corrupt streams`() {
        assertThrows<PcapFormatException> { PcapStreamReader(ByteArrayInputStream(ByteArray(24))).readHeader() }
        val good = PcapBuilder.pcapFile(listOf(PcapBuilder.record(ByteArray(100), 1)))
        assertThrows<PcapFormatException> { PcapStreamReader(ByteArrayInputStream(good.copyOf(good.size - 10))).next() }
        val huge = good.copyOf().also { ByteBuffer.wrap(it).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(24 + 8, 50_000_000) }
        assertThrows<PcapFormatException> { PcapStreamReader(ByteArrayInputStream(huge)).next() }
    }
}
