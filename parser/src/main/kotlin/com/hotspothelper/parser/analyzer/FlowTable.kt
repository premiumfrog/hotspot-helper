package com.hotspothelper.parser.analyzer

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.net.IpAddress

// Per-flow counters and per-client sightings, with dirty tracking for batched writes.
// Bounded LRU maps keep memory flat on long sessions.
internal class FlowTable(private val sessionId: Long, private val maxFlows: Int = 16_384, private val maxNames: Int = 8_192) {
    private class MutableFlow(val firstTs: Long) {
        var lastTs = firstTs
        var packetsUp = 0L
        var packetsDown = 0L
        var bytesUp = 0L
        var bytesDown = 0L
        var label: String? = null
    }

    private class ClientSighting(val firstTs: Long, var lastTs: Long, var lastEmittedTs: Long)

    private val flows = lruMap<FlowKey, MutableFlow>(maxFlows)
    private val dirtyFlows = LinkedHashSet<FlowKey>()
    private val namesByServer = lruMap<IpAddress, String>(maxNames)
    private val clients = lruMap<Pair<String, String>, ClientSighting>(4_096)
    private val dirtyClients = LinkedHashSet<Pair<String, String>>()

    // @param upstream Boolean - packet went client to server
    // @param wireBytes Int - original packet length
    fun record(key: FlowKey, upstream: Boolean, wireBytes: Int, tsMicros: Long) {
        val flow = flows.getOrPut(key) { MutableFlow(tsMicros) }
        flow.lastTs = maxOf(flow.lastTs, tsMicros)
        if (upstream) {
            flow.packetsUp++
            flow.bytesUp += wireBytes
        } else {
            flow.packetsDown++
            flow.bytesDown += wireBytes
        }
        dirtyFlows += key
    }

    // An explicit name for the flow (SNI or HTTP Host) beats a DNS-derived one.
    fun label(key: FlowKey, name: String) {
        flows[key]?.let {
            it.label = name
            dirtyFlows += key
        }
    }

    // Remembers which name resolved to an address, for labelling later flows.
    fun rememberName(address: IpAddress, name: String) {
        namesByServer[address] = name
    }

    fun seenClient(mac: String, ip: IpAddress, tsMicros: Long) {
        val key = mac to ip.toCanonicalString()
        val sighting = clients[key]
        if (sighting == null) {
            clients[key] = ClientSighting(tsMicros, tsMicros, tsMicros)
            dirtyClients += key
        } else {
            sighting.lastTs = maxOf(sighting.lastTs, tsMicros)
            if (sighting.lastTs - sighting.lastEmittedTs >= CLIENT_REFRESH_MICROS) {
                sighting.lastEmittedTs = sighting.lastTs
                dirtyClients += key
            }
        }
    }

    fun drain(): AnalyzerUpdates {
        val flowRows = dirtyFlows.mapNotNull { key ->
            val f = flows[key] ?: return@mapNotNull null
            FlowRecord(
                sessionId = sessionId,
                proto = key.transport,
                srcIp = key.client.toCanonicalString(),
                srcPort = key.clientPort,
                dstIp = key.server.toCanonicalString(),
                dstPort = key.serverPort,
                label = f.label ?: namesByServer[key.server],
                packetsUp = f.packetsUp,
                packetsDown = f.packetsDown,
                bytesUp = f.bytesUp,
                bytesDown = f.bytesDown,
                firstTsMicros = f.firstTs,
                lastTsMicros = f.lastTs,
            )
        }
        val clientRows = dirtyClients.mapNotNull { key ->
            val c = clients[key] ?: return@mapNotNull null
            ClientRecord(sessionId, key.first, key.second, null, c.firstTs, c.lastTs)
        }
        dirtyFlows.clear()
        dirtyClients.clear()
        return AnalyzerUpdates(flowRows, clientRows)
    }

    private companion object {
        const val CLIENT_REFRESH_MICROS = 5_000_000L
    }
}

// Access-ordered map that drops its least recently used entry past maxSize.
internal fun <K, V> lruMap(maxSize: Int): MutableMap<K, V> = object : LinkedHashMap<K, V>(256, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
}
