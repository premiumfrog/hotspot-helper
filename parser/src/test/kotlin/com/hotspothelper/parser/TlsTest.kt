package com.hotspothelper.parser

import com.hotspothelper.parser.fixtures.AnalyzerHarness
import com.hotspothelper.parser.fixtures.PcapBuilder
import com.hotspothelper.parser.fixtures.PcapBuilder.ACK
import com.hotspothelper.parser.fixtures.PcapBuilder.SYN
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TlsTest {
    private val client = "192.168.43.60"
    private val server = "198.51.100.7"

    private fun handshake(h: AnalyzerHarness, port: Int, vararg segments: ByteArray, snaplen: Int = Int.MAX_VALUE) {
        var seq = 100L
        h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(port, 443, seq++, SYN)))
        segments.forEach { s ->
            h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(port, 443, seq, ACK, s)), snaplen = snaplen)
            seq += s.size
        }
    }

    @Test
    fun `reads sni alpn and tls 1_3 from supported_versions`() {
        val h = AnalyzerHarness()
        handshake(h, 51000, PcapBuilder.clientHello("www.example.com", listOf("h2", "http/1.1")))
        val e = h.tls.single()
        assertEquals("www.example.com", e.sni)
        assertEquals(listOf("h2", "http/1.1"), e.alpn)
        assertEquals("TLS 1.3", e.tlsVersion)
        assertEquals(443, e.port)
    }

    @Test
    fun `hello without sni falls back to legacy version`() {
        val h = AnalyzerHarness()
        handshake(h, 51001, PcapBuilder.clientHello(null, alpn = emptyList(), tls13 = false))
        val e = h.tls.single()
        assertNull(e.sni)
        assertTrue(e.alpn.isEmpty())
        assertEquals("TLS 1.2", e.tlsVersion)
    }

    @Test
    fun `hello split across segments is reassembled`() {
        val h = AnalyzerHarness()
        val hello = PcapBuilder.clientHello("split.example", padding = 1800)
        handshake(h, 51002, hello.copyOfRange(0, 700), hello.copyOfRange(700, 1400), hello.copyOfRange(1400, hello.size))
        assertEquals("split.example", h.tls.single().sni)
    }

    @Test
    fun `truncated hello still yields an early sni`() {
        val h = AnalyzerHarness()
        handshake(h, 51003, PcapBuilder.clientHello("trunc.example", padding = 1000), snaplen = 256)
        val e = h.tls.single()
        assertEquals("trunc.example", e.sni)
    }

    @Test
    fun `flows are labelled from sni and dns`() {
        val h = AnalyzerHarness()
        handshake(h, 51004, PcapBuilder.clientHello("label.example"))
        val flow = h.analyzer.drainUpdates().flows.single { it.dstPort == 443 }
        assertEquals("label.example", flow.label)
        assertEquals(client, flow.srcIp)
        assertEquals(2L, flow.packetsUp)
        assertTrue(h.analyzer.drainUpdates().flows.isEmpty())
        val clients = AnalyzerHarness().apply { handshake(this, 1, PcapBuilder.clientHello("x")) }.analyzer.drainUpdates().clients
        assertEquals(PcapBuilder.CLIENT_MAC, clients.single().mac)
    }
}
