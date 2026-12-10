package com.hotspothelper.service.pipeline

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.data.event.EventBatch
import com.hotspothelper.parser.analyzer.AnalyzerEvent
import com.hotspothelper.parser.analyzer.AnalyzerUpdates

// Collects analyzer output between flushes so the database sees one transaction per 250 ms, not one per packet.
// Not thread-safe; the session pipeline guards it with the analyzer's lock.
class EventBatcher {
    private val dns = ArrayList<DnsEvent>()
    private val http = ArrayList<HttpEvent>()
    private val tls = ArrayList<TlsEvent>()
    private val flows = LinkedHashMap<FlowKeyText, FlowRecord>()
    private val clients = LinkedHashMap<String, ClientRecord>()

    val pendingEvents: Int get() = dns.size + http.size + tls.size

    fun add(events: List<AnalyzerEvent>) {
        events.forEach { event ->
            when (event) {
                is AnalyzerEvent.Dns -> dns += event.event
                is AnalyzerEvent.Http -> http += event.event
                is AnalyzerEvent.Tls -> tls += event.event
            }
        }
    }

    // Later updates for the same flow or client replace earlier ones; they carry cumulative counters.
    fun add(updates: AnalyzerUpdates) {
        updates.flows.forEach { flows[FlowKeyText.of(it)] = it }
        updates.clients.forEach { clients[it.ip + '|' + it.mac] = it }
    }

    // Returns everything collected and starts a new batch.
    fun drain(): EventBatch {
        val batch = EventBatch(dns.toList(), http.toList(), tls.toList(), flows.values.toList(), clients.values.toList())
        dns.clear()
        http.clear()
        tls.clear()
        flows.clear()
        clients.clear()
        return batch
    }

    private data class FlowKeyText(val proto: String, val src: String, val sp: Int, val dst: String, val dp: Int) {
        companion object {
            fun of(flow: FlowRecord) = FlowKeyText(flow.proto.name, flow.srcIp, flow.srcPort, flow.dstIp, flow.dstPort)
        }
    }
}
