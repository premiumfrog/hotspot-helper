package com.hotspothelper.parser.analyzer

import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.FlowRecord
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr

// What the analyzer needs to know about the session.
// @param clientNetworks List<IpCidr> - hotspot subnets; addresses inside them are clients
// @param gatewayAddresses Set<IpAddress> - the phone's own addresses, never treated as clients
data class AnalyzerConfig(
    val sessionId: Long,
    val clientNetworks: List<IpCidr>,
    val gatewayAddresses: Set<IpAddress> = emptySet(),
) {
    fun isClient(address: IpAddress): Boolean =
        address !in gatewayAddresses && clientNetworks.any { address in it }
}

// A parsed protocol event ready to be stored and shown.
sealed interface AnalyzerEvent {
    data class Dns(val event: DnsEvent) : AnalyzerEvent

    data class Http(val event: HttpEvent) : AnalyzerEvent

    data class Tls(val event: TlsEvent) : AnalyzerEvent
}

// Flow and client rows changed since the last drain.
data class AnalyzerUpdates(val flows: List<FlowRecord>, val clients: List<ClientRecord>)

data class AnalyzerStats(val packets: Long, val malformed: Long, val unsupported: Long)

// A connection normalised so the client side always comes first.
data class FlowKey(
    val transport: Transport,
    val client: IpAddress,
    val clientPort: Int,
    val server: IpAddress,
    val serverPort: Int,
)
