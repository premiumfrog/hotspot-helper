package com.hotspothelper.parser

import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.parser.bytes.MalformedPacketException
import com.hotspothelper.parser.dns.DnsCodec
import com.hotspothelper.parser.fixtures.AnalyzerHarness
import com.hotspothelper.parser.fixtures.PcapBuilder
import com.hotspothelper.parser.fixtures.PcapBuilder.Bytes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DnsTest {
    private val client = "192.168.43.23"
    private val gateway = "192.168.43.1"

    @Test
    fun `joins a udp query with its compressed response`() {
        val h = AnalyzerHarness()
        h.feed(
            PcapBuilder.v4Frame(client, gateway, 17, PcapBuilder.udp(40000, 53, PcapBuilder.dnsQuery(0x1234, "example.com", DnsTypes.A))),
        )
        val response = PcapBuilder.dnsResponseCompressed(
            0x1234,
            "example.com",
            DnsTypes.A,
            0,
            listOf(IpAddress.parse("93.184.216.34")!!.bytes, IpAddress.parse("93.184.216.35")!!.bytes),
        )
        h.feed(
            PcapBuilder.v4Frame(gateway, client, 17, PcapBuilder.udp(53, 40000, response), srcMac = PcapBuilder.GATEWAY_MAC),
            stepMicros = 12_000,
        )
        val event = h.dns.single()
        assertEquals("example.com", event.qname)
        assertEquals(DnsTypes.A, event.qtype)
        assertEquals(0, event.rcode)
        assertEquals(listOf("93.184.216.34", "93.184.216.35"), event.answers)
        assertEquals(12L, event.latencyMs)
        assertEquals(client, event.clientIp)
        assertEquals(Transport.UDP, event.transport)
    }

    @Test
    fun `aaaa https and nxdomain over ipv6`() {
        val h = AnalyzerHarness()
        val c6 = "2001:db8:1::23"
        val s6 = "2001:4860:4860::8888"
        h.feed(PcapBuilder.v6Frame(c6, s6, 17, PcapBuilder.udp(5000, 53, PcapBuilder.dnsQuery(1, "v6.example", DnsTypes.AAAA))))
        h.feed(
            PcapBuilder.v6Frame(
                s6,
                c6,
                17,
                PcapBuilder.udp(
                    53,
                    5000,
                    PcapBuilder.dnsResponseCompressed(1, "v6.example", DnsTypes.AAAA, 0, listOf(IpAddress.parse("2001:db8::5")!!.bytes)),
                ),
            ),
        )
        val svcb = Bytes().u16(
            1,
        ).u8(0).u16(1).u16(3).u8(2).ascii("h2").u16(4).u16(4).raw(IpAddress.parse("1.2.3.4")!!.bytes).u16(5).u16(2).u16(0).build()
        h.feed(PcapBuilder.v6Frame(c6, s6, 17, PcapBuilder.udp(5001, 53, PcapBuilder.dnsQuery(2, "svc.example", DnsTypes.HTTPS))))
        h.feed(
            PcapBuilder.v6Frame(
                s6,
                c6,
                17,
                PcapBuilder.udp(53, 5001, PcapBuilder.dnsResponseCompressed(2, "svc.example", DnsTypes.HTTPS, 0, listOf(svcb))),
            ),
        )
        h.feed(PcapBuilder.v6Frame(c6, s6, 17, PcapBuilder.udp(5002, 53, PcapBuilder.dnsQuery(3, "nope.example", DnsTypes.A))))
        h.feed(
            PcapBuilder.v6Frame(
                s6,
                c6,
                17,
                PcapBuilder.udp(53, 5002, PcapBuilder.dnsResponseCompressed(3, "nope.example", DnsTypes.A, 3, emptyList())),
            ),
        )

        val (aaaa, https, nx) = h.dns
        assertEquals(listOf("2001:db8::5"), aaaa.answers)
        assertEquals(c6, aaaa.clientIp)
        assertEquals("HTTPS 1 . alpn=h2 ipv4hint=1.2.3.4 ech", https.answers.single())
        assertEquals(3, nx.rcode)
        assertTrue(nx.answers.isEmpty())
    }

    @Test
    fun `dns over tcp with the length prefix split across segments`() {
        val h = AnalyzerHarness()
        val query = PcapBuilder.tcpDnsFrame(PcapBuilder.dnsQuery(9, "tcp.example", DnsTypes.A))
        val response = PcapBuilder.tcpDnsFrame(
            PcapBuilder.dnsResponseCompressed(9, "tcp.example", DnsTypes.A, 0, listOf(IpAddress.parse("10.9.9.9")!!.bytes)),
        )
        h.feed(PcapBuilder.v4Frame(client, gateway, 6, PcapBuilder.tcp(41000, 53, 100, PcapBuilder.SYN)))
        h.feed(PcapBuilder.v4Frame(client, gateway, 6, PcapBuilder.tcp(41000, 53, 101, PcapBuilder.ACK, query.copyOfRange(0, 1))))
        h.feed(PcapBuilder.v4Frame(client, gateway, 6, PcapBuilder.tcp(41000, 53, 102, PcapBuilder.ACK, query.copyOfRange(1, query.size))))
        h.feed(PcapBuilder.v4Frame(gateway, client, 6, PcapBuilder.tcp(53, 41000, 500, PcapBuilder.SYN or PcapBuilder.ACK)))
        h.feed(PcapBuilder.v4Frame(gateway, client, 6, PcapBuilder.tcp(53, 41000, 501, PcapBuilder.ACK, response)))
        val event = h.dns.single()
        assertEquals(Transport.TCP, event.transport)
        assertEquals(listOf("10.9.9.9"), event.answers)
    }

    @Test
    fun `reassembles a fragmented udp response`() {
        val h = AnalyzerHarness()
        val server = "8.8.8.8"
        h.feed(PcapBuilder.v4Frame(client, server, 17, PcapBuilder.udp(33333, 53, PcapBuilder.dnsQuery(77, "big.example", DnsTypes.A))))
        val answers = List(100) { i -> byteArrayOf(10, 0, (i / 256).toByte(), i.toByte()) }
        val udp = PcapBuilder.udp(53, 33333, PcapBuilder.dnsResponseCompressed(77, "big.example", DnsTypes.A, 0, answers))
        val cut = 1480
        val first = PcapBuilder.ipv4(server, client, 17, udp.copyOfRange(0, cut), id = 999, moreFragments = true)
        val second = PcapBuilder.ipv4(server, client, 17, udp.copyOfRange(cut, udp.size), id = 999, fragmentOffset = cut)
        // Deliver out of order: the tail first.
        h.feed(PcapBuilder.ethernet(second, 0x0800, src = PcapBuilder.GATEWAY_MAC))
        assertTrue(h.dns.isEmpty())
        h.feed(PcapBuilder.ethernet(first, 0x0800, src = PcapBuilder.GATEWAY_MAC))
        assertEquals(64, h.dns.single().answers.size)
    }

    @Test
    fun `unanswered query is reported at finish`() {
        val h = AnalyzerHarness()
        h.feed(PcapBuilder.v4Frame(client, gateway, 17, PcapBuilder.udp(40001, 53, PcapBuilder.dnsQuery(5, "lost.example", DnsTypes.A))))
        assertTrue(h.dns.isEmpty())
        h.finish()
        val event = h.dns.single()
        assertNull(event.rcode)
        assertNull(event.latencyMs)
    }

    @Test
    fun `pointer loops and forward pointers are rejected`() {
        val loop = Bytes().u16(1).u16(0x8180).u16(1).u16(0).u16(0).u16(0).u16(0xC00C).u16(1).u16(1).build()
        assertThrows<MalformedPacketException> { DnsCodec.decode(loop) }
        val forward = Bytes().u16(1).u16(0x8180).u16(1).u16(0).u16(0).u16(0).u16(0xC020).u16(1).u16(1).raw(ByteArray(20)).build()
        assertThrows<MalformedPacketException> { DnsCodec.decode(forward) }
    }
}
