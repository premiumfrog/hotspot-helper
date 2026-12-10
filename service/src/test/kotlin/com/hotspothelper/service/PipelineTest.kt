package com.hotspothelper.service

import com.hotspothelper.capture.CapturedRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr
import com.hotspothelper.data.event.EventBatch
import com.hotspothelper.parser.analyzer.AnalyzerConfig
import com.hotspothelper.parser.analyzer.TrafficAnalyzer
import com.hotspothelper.parser.pcap.PcapRecord
import com.hotspothelper.service.block.BlockedQueryMatcher
import com.hotspothelper.service.block.PendingBlock
import com.hotspothelper.service.block.RuleHitTracker
import com.hotspothelper.service.pipeline.EventIdAllocator
import com.hotspothelper.service.pipeline.PipelineSink
import com.hotspothelper.service.pipeline.SessionPipeline
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class PipelineTest {
    @Test
    fun `event ids carry the session in the high bits`() {
        val ids = EventIdAllocator(3)
        assertEquals((3L shl 32) + 1, ids.next())
        assertEquals((3L shl 32) + 2, ids.next())
        assertThrows(IllegalArgumentException::class.java) { EventIdAllocator(0) }
    }

    @Test
    fun `blocked queries mark the matching event once, by client, name and time`() {
        val matcher = BlockedQueryMatcher(windowMillis = 1_000)
        matcher.add(PendingBlock(10_000, "192.168.43.2", "Ads.Example.com."))
        val events = listOf(dns(1, "ads.example.com", "192.168.43.3", 10_000), dns(2, "ads.example.com", "192.168.43.2", 10_200))
        val marked = matcher.mark(events)
        assertFalse(marked[0].blocked)
        assertTrue(marked[1].blocked)
        assertEquals(0, matcher.size)
        matcher.add(PendingBlock(10_000, "192.168.43.2", "late.example"))
        assertEquals(emptyList<PendingBlock>(), matcher.expire(10_500))
        assertEquals(1, matcher.expire(12_000).size)
    }

    @Test
    fun `rule hits combine resolver blocks with iptables deltas and survive counter resets`() {
        val tracker = RuleHitTracker()
        tracker.onResolverBlock(1)
        tracker.onResolverBlock(1)
        assertEquals(mapOf(1L to 2L, 5L to 10L), tracker.drain(mapOf(5L to 10L)))
        assertEquals(mapOf(5L to 4L), tracker.drain(mapOf(5L to 14L)))
        // Chains rebuilt after a rule edit: the counter restarted from zero.
        assertEquals(mapOf(5L to 3L), tracker.drain(mapOf(5L to 3L)))
        assertEquals(emptyMap<Long, Long>(), tracker.drain(mapOf(5L to 3L)))
    }

    @Test
    fun `pipeline parses, marks blocks and writes the last batch on finish`() = runBlocking {
        val records = Channel<CapturedRecord>(Channel.UNLIMITED)
        val stored = mutableListOf<EventBatch>()
        val live = mutableListOf<FeedItem>()
        val sink = object : PipelineSink {
            override suspend fun store(batch: EventBatch) {
                stored += batch
            }

            override suspend fun markStoredBlocked(block: PendingBlock) = Unit

            override fun live(items: List<FeedItem>) {
                live += items
            }
        }
        val config = AnalyzerConfig(1, listOf(IpCidr.parse("192.168.43.0/24")!!), setOf(IpAddress.parse("192.168.43.1")!!))
        val analyzer = TrafficAnalyzer(config, EventIdAllocator(1)::next)
        val pipeline = SessionPipeline(records, analyzer, sink, clock = { 0L }, flushIntervalMs = 60_000)
        coroutineScope {
            pipeline.start(this)
            pipeline.onBlocked(PendingBlock(0, "192.168.43.2", "ads.example.com"))
            val frame = dnsQueryFrame("192.168.43.2", "192.168.43.1", "ads.example.com")
            records.send(CapturedRecord(PcapRecord(1_000, frame.size, frame, 1), PacketRef("capture-000.pcap", 24)))
            records.close()
            pipeline.finish()
        }
        val dns = stored.flatMap { it.dns }.single()
        assertEquals("ads.example.com", dns.qname)
        assertTrue(dns.blocked)
        assertEquals(PacketRef("capture-000.pcap", 24), dns.ref)
        assertTrue(live.single().blocked)
        assertEquals(1L, pipeline.stats.packets)
    }

    private fun dns(id: Long, name: String, client: String, atMillis: Long) = DnsEvent(
        id = id,
        sessionId = 1,
        tsMicros = atMillis * 1_000,
        clientIp = client,
        serverIp = "192.168.43.1",
        transport = Transport.UDP,
        qname = name,
        qtype = 1,
        rcode = null,
        answers = emptyList(),
        latencyMs = null,
        blocked = false,
        ref = null,
    )

    // Ethernet + IPv4 + UDP + DNS A query, enough for the analyzer to emit an unanswered query on finish.
    private fun dnsQueryFrame(src: String, dst: String, name: String): ByteArray {
        val dns = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
            name.split('.').forEach { label ->
                write(label.length)
                write(label.toByteArray())
            }
            write(byteArrayOf(0, 0, 1, 0, 1))
        }.toByteArray()
        val udpLength = 8 + dns.size
        val udp = byteArrayOf(0x9c.toByte(), 0x40, 0, 53, (udpLength shr 8).toByte(), udpLength.toByte(), 0, 0) + dns
        val totalLength = 20 + udp.size
        val ip = byteArrayOf(0x45, 0, (totalLength shr 8).toByte(), totalLength.toByte(), 0, 1, 0x40, 0, 64, 17, 0, 0) +
            address(src) + address(dst)
        val ethernet = ByteArray(12) { 2 } + byteArrayOf(0x08, 0x00)
        return ethernet + ip + udp
    }

    private fun address(text: String) = text.split('.').map { it.toInt().toByte() }.toByteArray()
}
