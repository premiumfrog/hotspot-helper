package com.hotspothelper.parser.analyzer

import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.parser.bytes.MalformedPacketException
import com.hotspothelper.parser.decode.FragmentReassembler
import com.hotspothelper.parser.decode.IpPacket
import com.hotspothelper.parser.decode.PacketDecoder
import com.hotspothelper.parser.dns.DnsCodec
import com.hotspothelper.parser.dns.DnsMessage
import com.hotspothelper.parser.pcap.PcapRecord

// Turns captured packets into DNS, HTTP and TLS events plus flow and client counters.
// One instance per session; not thread-safe, so the service drives it from one coroutine.
// @param config AnalyzerConfig - session id and which addresses are clients
// @param nextId () -> Long - allocator for event ids, unique within the database
class TrafficAnalyzer(private val config: AnalyzerConfig, private val nextId: () -> Long) {
    private val flows = FlowTable(config.sessionId)
    private val fragments = FragmentReassembler()
    private val dns = DnsTracker(config, nextId, flows::rememberName)
    private val connections = lruConnections()
    private val output = ArrayList<AnalyzerEvent>()
    private var packets = 0L
    private var malformed = 0L
    private var unsupported = 0L
    private var lastExpiryMicros = 0L

    val stats: AnalyzerStats get() = AnalyzerStats(packets, malformed, unsupported)

    private val sink = object : ConnectionSink {
        override fun http(event: HttpEvent) {
            output += AnalyzerEvent.Http(event)
        }

        override fun tls(event: TlsEvent) {
            output += AnalyzerEvent.Tls(event)
        }

        override fun dns(flow: FlowKey, upstream: Boolean, message: DnsMessage, ref: PacketRef?) {
            dns.onMessage(flow, upstream, message, currentTs, ref).forEach { output += AnalyzerEvent.Dns(it) }
        }

        override fun label(flow: FlowKey, name: String) = flows.label(flow, name)
    }
    private var currentTs = 0L

    // Parses one record. Never throws: malformed input is counted and skipped.
    // @param record PcapRecord - captured packet
    // @param ref PacketRef? - where the record lives on disk, copied into events
    fun parse(record: PcapRecord, ref: PacketRef?): List<AnalyzerEvent> {
        output.clear()
        packets++
        currentTs = record.tsMicros
        try {
            decode(record, ref)
        } catch (_: MalformedPacketException) {
            malformed++
        } catch (_: IndexOutOfBoundsException) {
            malformed++
        } catch (_: IllegalArgumentException) {
            malformed++
        } catch (_: ArithmeticException) {
            malformed++
        }
        if (record.tsMicros - lastExpiryMicros > EXPIRY_INTERVAL_MICROS) {
            lastExpiryMicros = record.tsMicros
            expire(record.tsMicros, force = false)
        }
        return output.toList()
    }

    // Flow and client rows changed since the previous call.
    fun drainUpdates(): AnalyzerUpdates = flows.drain()

    // Flushes unanswered queries and open connections at session end.
    fun finish(): List<AnalyzerEvent> {
        output.clear()
        expire(Long.MAX_VALUE, force = true)
        return output.toList()
    }

    private fun decode(record: PcapRecord, ref: PacketRef?) {
        val data = record.data
        val link = PacketDecoder.decodeLink(data, record.linkType)
        if (link.etherType != PacketDecoder.ETHERTYPE_IPV4 && link.etherType != PacketDecoder.ETHERTYPE_IPV6) {
            unsupported++
            return
        }
        val ip = PacketDecoder.decodeIp(data, link.payloadOffset)
        if (link.sourceMac != null && config.isClient(ip.source)) flows.seenClient(link.sourceMac, ip.source, record.tsMicros)

        var payload = data
        var offset = ip.payloadOffset
        var captured = ip.capturedPayload
        var declared = ip.payloadLength
        if (ip.fragment != null) {
            val whole = fragments.add(ip, data.copyOfRange(ip.payloadOffset, ip.payloadOffset + ip.capturedPayload), record.tsMicros)
                ?: return
            payload = whole
            offset = 0
            captured = whole.size
            declared = whole.size
        }
        when (ip.protocol) {
            PacketDecoder.PROTO_TCP -> onTcp(ip, payload, offset, captured, declared, record, ref)
            PacketDecoder.PROTO_UDP -> onUdp(ip, payload, offset, captured, declared, record, ref)
            else -> unsupported++
        }
    }

    @Suppress("LongParameterList")
    private fun onTcp(ip: IpPacket, data: ByteArray, offset: Int, captured: Int, declared: Int, record: PcapRecord, ref: PacketRef?) {
        val segment = PacketDecoder.decodeTcp(data, offset, captured, declared)
        val (key, upstream) = orient(Transport.TCP, ip.source, segment.sourcePort, ip.destination, segment.destinationPort)
        flows.record(key, upstream, record.originalLength, record.tsMicros)
        val existing = connections[key]
        if (existing == null && segment.payloadLength == 0 && !segment.syn) return
        val connection = existing ?: TcpConnection(key, config.sessionId, nextId, sink).also { connections[key] = it }
        val payload = data.copyOfRange(segment.payloadOffset, segment.payloadOffset + segment.capturedPayload.coerceAtLeast(0))
        connection.onSegment(
            upstream = upstream,
            sequence = segment.sequence,
            payload = payload,
            declaredLength = segment.payloadLength,
            flags = TcpConnection.SegmentFlags(segment.syn, segment.fin, segment.rst),
            tsMicros = record.tsMicros,
            ref = ref,
        )
        if (connection.closed) {
            connection.finish()
            connections.remove(key)
        }
    }

    @Suppress("LongParameterList")
    private fun onUdp(ip: IpPacket, data: ByteArray, offset: Int, captured: Int, declared: Int, record: PcapRecord, ref: PacketRef?) {
        val udp = PacketDecoder.decodeUdp(data, offset, captured, declared)
        val (key, upstream) = orient(Transport.UDP, ip.source, udp.sourcePort, ip.destination, udp.destinationPort)
        flows.record(key, upstream, record.originalLength, record.tsMicros)
        if (key.serverPort != DNS_PORT) return
        val available = minOf(udp.payloadLength, data.size - udp.payloadOffset)
        if (available < udp.payloadLength) return
        val message = DnsCodec.decode(data, udp.payloadOffset, available)
        dns.onMessage(key, upstream, message, record.tsMicros, ref).forEach { output += AnalyzerEvent.Dns(it) }
    }

    // Puts the client side first; falls back to port heuristics when neither side is a known client.
    private fun orient(transport: Transport, src: IpAddress, sp: Int, dst: IpAddress, dp: Int): Pair<FlowKey, Boolean> {
        val upstream = when {
            config.isClient(src) -> true
            config.isClient(dst) -> false
            else -> dp < sp
        }
        return if (upstream) FlowKey(transport, src, sp, dst, dp) to true else FlowKey(transport, dst, dp, src, sp) to false
    }

    private fun expire(nowMicros: Long, force: Boolean) {
        dns.expire(nowMicros, force).forEach { output += AnalyzerEvent.Dns(it) }
        val iterator = connections.values.iterator()
        while (iterator.hasNext()) {
            val connection = iterator.next()
            if (force || nowMicros - connection.lastActivityMicros > CONNECTION_IDLE_MICROS) {
                connection.finish()
                iterator.remove()
            } else {
                connection.expireRequests(nowMicros, HTTP_RESPONSE_TIMEOUT_MICROS)
            }
        }
    }

    // Evicted connections still flush their pending events into the current output.
    private fun lruConnections(): MutableMap<FlowKey, TcpConnection> =
        object : LinkedHashMap<FlowKey, TcpConnection>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FlowKey, TcpConnection>): Boolean {
                if (size <= MAX_CONNECTIONS) return false
                eldest.value.finish()
                return true
            }
        }

    private companion object {
        const val DNS_PORT = 53
        const val MAX_CONNECTIONS = 4_096
        const val EXPIRY_INTERVAL_MICROS = 1_000_000L
        const val CONNECTION_IDLE_MICROS = 300_000_000L
        const val HTTP_RESPONSE_TIMEOUT_MICROS = 60_000_000L
    }
}
