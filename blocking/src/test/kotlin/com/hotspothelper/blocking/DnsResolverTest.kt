package com.hotspothelper.blocking

import com.hotspothelper.blocking.dns.BlockedQuery
import com.hotspothelper.blocking.dns.BlockingDnsResolver
import com.hotspothelper.blocking.dns.BlocklistMatcher
import com.hotspothelper.blocking.dns.DnsDecision
import com.hotspothelper.blocking.dns.DnsResolverServer
import com.hotspothelper.blocking.dns.DnsResponder
import com.hotspothelper.blocking.dns.PlainUpstreamDns
import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.net.DomainName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.model.settings.BlockedResponse
import com.hotspothelper.parser.dns.DnsCodec
import com.hotspothelper.parser.dns.DnsEncoder
import com.hotspothelper.parser.dns.DnsQuestion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import kotlin.random.Random

class DnsResolverTest {
    private val client = requireNotNull(IpAddress.parse("192.168.43.20"))
    private val other = requireNotNull(IpAddress.parse("192.168.43.21"))

    private fun domain(id: Long, name: String, subdomains: Boolean, scope: IpAddress? = null) =
        ValidatedRule.Domain(id, requireNotNull(DomainName.parse(name)), subdomains, scope)

    private val matcher = BlocklistMatcher(
        listOf(
            domain(1, "ads.example.com", subdomains = false),
            domain(2, "tracker.net", subdomains = true),
            domain(3, "games.example.org", subdomains = true, scope = requireNotNull(IpAddress.parse("192.168.43.21"))),
        ),
    )

    private fun query(name: String, type: Int, id: Int = 0x1234) = DnsEncoder.encode(id, 0x0100, listOf(DnsQuestion(name, type, 1)))

    @Test
    fun `matcher handles exact, suffix, case, trailing dot and client scope`() {
        assertEquals(1L, matcher.match("ADS.example.com.", client)?.id)
        assertNull(matcher.match("x.ads.example.com", client))
        assertEquals(2L, matcher.match("tracker.net", client)?.id)
        assertEquals(2L, matcher.match("a.b.tracker.net", client)?.id)
        assertNull(matcher.match("nottracker.net", client))
        assertNull(matcher.match("games.example.org", client))
        assertEquals(3L, matcher.match("play.games.example.org", other)?.id)
        assertNull(BlocklistMatcher.EMPTY.match("tracker.net", client))
    }

    @Test
    fun `blocked names get zero addresses, NODATA for other types, or NXDOMAIN`() {
        fun answer(type: Int, mode: BlockedResponse) =
            DnsCodec.decode((DnsResponder.decide(query("tracker.net", type), client, matcher, mode) as DnsDecision.Respond).bytes)

        val a = answer(DnsTypes.A, BlockedResponse.ZERO_ADDRESS)
        assertEquals(0x1234, a.id)
        assertEquals("0.0.0.0", a.answers.single().text)
        assertEquals("::", answer(DnsTypes.AAAA, BlockedResponse.ZERO_ADDRESS).answers.single().text)
        val https = answer(65, BlockedResponse.ZERO_ADDRESS)
        assertEquals(0, https.rcode)
        assertTrue(https.answers.isEmpty())
        assertEquals(3, answer(DnsTypes.A, BlockedResponse.NXDOMAIN).rcode)
    }

    @Test
    fun `garbage is ignored or answered with FORMERR, allowed names are forwarded`() {
        assertEquals(DnsDecision.Ignore, DnsResponder.decide(byteArrayOf(1, 2, 3), client, matcher, BlockedResponse.ZERO_ADDRESS))
        val truncated = query("example.com", DnsTypes.A).copyOf(14)
        val formerr = DnsResponder.decide(truncated, client, matcher, BlockedResponse.ZERO_ADDRESS) as DnsDecision.Respond
        assertEquals(1, DnsCodec.decode(formerr.bytes).rcode)
        assertTrue(
            DnsResponder.decide(query("example.com", DnsTypes.A), client, matcher, BlockedResponse.ZERO_ADDRESS) is DnsDecision.Forward,
        )
        assertEquals(2, DnsCodec.decode(requireNotNull(DnsResponder.servfail(query("example.com", DnsTypes.A)))).rcode)
        repeat(2_000) {
            val bytes = Random(it).nextBytes(Random(it).nextInt(0, 80))
            DnsResponder.decide(bytes, client, matcher, BlockedResponse.ZERO_ADDRESS)
            DnsResponder.servfail(bytes)
        }
    }

    @Test
    fun `server answers over UDP and TCP, forwards upstream and reports blocks`() = runBlocking {
        // A fake upstream that answers every query with 192.0.2.1.
        val upstreamServer = DnsResolverServer(0, { true }) { q, _, _ ->
            val m = DnsCodec.decode(q)
            DnsEncoder.encode(
                m.id,
                DnsEncoder.responseFlags(m, 0),
                m.questions,
                listOf(DnsEncoder.Answer(m.questions[0].name, 1, 30, byteArrayOf(192.toByte(), 0, 2, 1))),
            )
        }
        upstreamServer.start()
        val loopback = requireNotNull(IpAddress.parse("127.0.0.1"))
        val resolver = BlockingDnsResolver(PlainUpstreamDns({ listOf(loopback) }, port = upstreamServer.localPort, timeoutMs = 2_000))
        resolver.matcher = matcher
        val server = DnsResolverServer(0, { it == loopback }, resolver)
        server.start()
        try {
            // Subscribe before the query is sent; the flow has no replay.
            val blocked = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { resolver.blocked.first() } }
            val udpAnswer = DnsCodec.decode(udp(server.localPort, query("tracker.net", DnsTypes.A)))
            assertEquals("0.0.0.0", udpAnswer.answers.single().text)
            val event: BlockedQuery = blocked.await()
            assertEquals(2L, event.ruleId)
            assertEquals("192.0.2.1", DnsCodec.decode(udp(server.localPort, query("example.com", DnsTypes.A, 7))).answers.single().text)
            assertEquals("192.0.2.1", DnsCodec.decode(tcp(server.localPort, query("example.com", DnsTypes.A, 8))).answers.single().text)
        } finally {
            server.stop()
            upstreamServer.stop()
        }
    }

    @Test
    fun `clients outside the hotspot get no answer`() = runBlocking {
        val server = DnsResolverServer(0, { false }, BlockingDnsResolver({ _, _ -> null }))
        server.start()
        try {
            val socket = DatagramSocket().apply { soTimeout = 500 }
            socket.use {
                val q = query("example.com", DnsTypes.A)
                it.send(DatagramPacket(q, q.size, InetAddress.getLoopbackAddress(), server.localPort))
                val received = runCatching { it.receive(DatagramPacket(ByteArray(512), 512)) }
                assertTrue(received.isFailure)
            }
        } finally {
            server.stop()
        }
    }

    private fun udp(port: Int, q: ByteArray): ByteArray = DatagramSocket().use { socket ->
        socket.soTimeout = 5_000
        socket.send(DatagramPacket(q, q.size, InetAddress.getLoopbackAddress(), port))
        val buffer = ByteArray(4096)
        val packet = DatagramPacket(buffer, buffer.size)
        socket.receive(packet)
        buffer.copyOf(packet.length)
    }

    private fun tcp(port: Int, q: ByteArray): ByteArray = Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
        socket.soTimeout = 5_000
        DataOutputStream(socket.getOutputStream()).apply {
            writeShort(q.size)
            write(q)
            flush()
        }
        val input = DataInputStream(socket.getInputStream())
        ByteArray(input.readUnsignedShort()).also(input::readFully)
    }
}
