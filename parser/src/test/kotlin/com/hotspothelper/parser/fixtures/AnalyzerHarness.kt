package com.hotspothelper.parser.fixtures

import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr
import com.hotspothelper.parser.analyzer.AnalyzerConfig
import com.hotspothelper.parser.analyzer.AnalyzerEvent
import com.hotspothelper.parser.analyzer.TrafficAnalyzer

// Drives a TrafficAnalyzer with a hotspot-like config and collects what it emits.
class AnalyzerHarness {
    private var id = 0L
    private var ts = 1_700_000_000_000_000L
    val analyzer = TrafficAnalyzer(
        AnalyzerConfig(
            sessionId = 7,
            clientNetworks = listOf(IpCidr.parse("192.168.43.0/24")!!, IpCidr.parse("2001:db8:1::/64")!!),
            gatewayAddresses = setOf(IpAddress.parse("192.168.43.1")!!),
        ),
    ) { ++id }
    val events = ArrayList<AnalyzerEvent>()

    val dns: List<DnsEvent> get() = events.filterIsInstance<AnalyzerEvent.Dns>().map { it.event }
    val http: List<HttpEvent> get() = events.filterIsInstance<AnalyzerEvent.Http>().map { it.event }
    val tls: List<TlsEvent> get() = events.filterIsInstance<AnalyzerEvent.Tls>().map { it.event }

    // Feeds a frame at now + stepMicros and returns the events it produced.
    fun feed(frame: ByteArray, stepMicros: Long = 1_000, snaplen: Int = Int.MAX_VALUE): List<AnalyzerEvent> {
        ts += stepMicros
        val produced = analyzer.parse(PcapBuilder.record(frame, ts, snaplen), PacketRef("capture-000.pcap", ts))
        events += produced
        return produced
    }

    fun finish() {
        events += analyzer.finish()
    }
}
