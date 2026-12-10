package com.hotspothelper.parser

import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.parser.fixtures.AnalyzerHarness
import com.hotspothelper.parser.fixtures.PcapBuilder
import com.hotspothelper.parser.pcap.LinkType
import com.hotspothelper.parser.pcap.PcapRecord
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import kotlin.random.Random

// parse() must never throw, whatever bytes arrive.
class FuzzTest {
    private val linkTypes = intArrayOf(LinkType.ETHERNET, LinkType.LINUX_SLL, LinkType.LINUX_SLL2, LinkType.RAW, 9999)

    private val seeds: List<ByteArray> = listOf(
        PcapBuilder.v4Frame(
            "192.168.43.2",
            "192.168.43.1",
            17,
            PcapBuilder.udp(1000, 53, PcapBuilder.dnsQuery(1, "a.example", DnsTypes.A)),
        ),
        PcapBuilder.v4Frame(
            "192.168.43.1",
            "192.168.43.2",
            17,
            PcapBuilder.udp(53, 1000, PcapBuilder.dnsResponseCompressed(1, "a.example", DnsTypes.A, 0, listOf(byteArrayOf(1, 2, 3, 4)))),
        ),
        PcapBuilder.v4Frame(
            "192.168.43.2",
            "1.1.1.1",
            6,
            PcapBuilder.tcp(1000, 443, 1, PcapBuilder.ACK, PcapBuilder.clientHello("f.example")),
        ),
        PcapBuilder.v4Frame(
            "192.168.43.2",
            "1.1.1.1",
            6,
            PcapBuilder.tcp(1000, 80, 1, PcapBuilder.ACK, "GET / HTTP/1.1\r\nHost: f\r\n\r\n".toByteArray()),
        ),
        PcapBuilder.v4Frame(
            "1.1.1.1",
            "192.168.43.2",
            6,
            PcapBuilder.tcp(80, 1000, 1, PcapBuilder.ACK, "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nffff\r\n".toByteArray()),
        ),
        PcapBuilder.v6Frame(
            "2001:db8:1::2",
            "2001:db8::1",
            17,
            PcapBuilder.udp(1000, 53, PcapBuilder.dnsQuery(2, "b.example", DnsTypes.AAAA)),
        ),
        PcapBuilder.ethernet(PcapBuilder.ipv4("1.1.1.1", "192.168.43.2", 17, ByteArray(64), id = 5, moreFragments = true), 0x0800),
    )

    @Test
    fun `random bytes never throw`() {
        val random = Random(42)
        val h = AnalyzerHarness()
        repeat(20_000) {
            val bytes = random.nextBytes(random.nextInt(0, 400))
            val record = PcapRecord(it.toLong() * 1000, bytes.size + random.nextInt(0, 3), bytes, linkTypes[random.nextInt(linkTypes.size)])
            assertDoesNotThrow { h.analyzer.parse(record, PacketRef("f", 0)) }
        }
        assertDoesNotThrow { h.analyzer.finish() }
    }

    @Test
    fun `mutated valid packets never throw`() {
        val random = Random(7)
        val h = AnalyzerHarness()
        repeat(50_000) { i ->
            val bytes = seeds[random.nextInt(seeds.size)].copyOf()
            repeat(random.nextInt(1, 6)) {
                when (random.nextInt(4)) {
                    0 -> bytes[random.nextInt(bytes.size)] = random.nextInt().toByte()
                    1 -> bytes[random.nextInt(bytes.size)] = 0xFF.toByte()
                    2 -> bytes[random.nextInt(bytes.size)] = 0
                    else -> bytes[random.nextInt(bytes.size)] = (bytes[random.nextInt(bytes.size)] + 1).toByte()
                }
            }
            val cut = if (random.nextInt(5) == 0) random.nextInt(bytes.size + 1) else bytes.size
            val record = PcapRecord(i.toLong() * 997, bytes.size, bytes.copyOf(cut), LinkType.ETHERNET)
            assertDoesNotThrow { h.analyzer.parse(record, null) }
        }
        assertDoesNotThrow { h.analyzer.finish() }
        assertDoesNotThrow { h.analyzer.drainUpdates() }
    }
}
