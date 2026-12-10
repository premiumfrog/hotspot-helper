package com.hotspothelper.core.model.event

// Points at the raw record in a session's pcap files.
// Every event keeps one so the detail screen can show the packet bytes.
// @param pcapFile String - file name inside the session directory, e.g. capture-000.pcap
// @param byteOffset Long - offset of the record header in that file
data class PacketRef(val pcapFile: String, val byteOffset: Long)

enum class EventType { DNS, HTTP, TLS }

enum class Transport { UDP, TCP }

data class HttpHeader(val name: String, val value: String)

// A DNS query joined with its response by DNS id and 5-tuple.
// @param tsMicros Long - query time in epoch microseconds
// @param rcode Int? - null when no response was seen
// @param latencyMs Long? - response time minus query time
data class DnsEvent(
    val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val transport: Transport,
    val qname: String,
    val qtype: Int,
    val rcode: Int?,
    val answers: List<String>,
    val latencyMs: Long?,
    val blocked: Boolean,
    val ref: PacketRef?,
)

// One HTTP/1.x request and, when seen, its response.
// @param bodyPreview String? - first 4 KB of the response body; the full body stays in the pcap
data class HttpEvent(
    val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val port: Int,
    val method: String,
    val host: String?,
    val path: String,
    val status: Int?,
    val reqHeaders: List<HttpHeader>,
    val respHeaders: List<HttpHeader>,
    val contentType: String?,
    val bodyPreview: String?,
    val ref: PacketRef?,
)

// Hostname and protocol details from a TLS ClientHello.
// @param tlsVersion String - highest offered version, e.g. "TLS 1.3"
data class TlsEvent(
    val id: Long,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val serverIp: String,
    val port: Int,
    val sni: String?,
    val alpn: List<String>,
    val tlsVersion: String,
    val ref: PacketRef?,
)

// Per-connection counters, client side first.
// @param label String? - SNI, HTTP host or last DNS name for the server IP
data class FlowRecord(
    val sessionId: Long,
    val proto: Transport,
    val srcIp: String,
    val srcPort: Int,
    val dstIp: String,
    val dstPort: Int,
    val label: String?,
    val packetsUp: Long,
    val packetsDown: Long,
    val bytesUp: Long,
    val bytesDown: Long,
    val firstTsMicros: Long,
    val lastTsMicros: Long,
) {
    val packets: Long get() = packetsUp + packetsDown
}

// A device seen on the hotspot during a session.
data class ClientRecord(
    val sessionId: Long,
    val mac: String,
    val ip: String,
    val label: String?,
    val firstSeenMicros: Long,
    val lastSeenMicros: Long,
)

// One row in the live feed, built from any event type.
// @param blocked Boolean - DNS answer came from the block-mode resolver
data class FeedItem(
    val id: Long,
    val type: EventType,
    val sessionId: Long,
    val tsMicros: Long,
    val clientIp: String,
    val title: String,
    val subtitle: String,
    val blocked: Boolean = false,
) {
    // Stable list key across the in-memory window and paged rows.
    val key: String get() = "${type.name}:$id"
}

fun DnsEvent.toFeedItem(): FeedItem = FeedItem(
    id = id,
    type = EventType.DNS,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    title = qname,
    subtitle = buildString {
        append(DnsTypes.name(qtype))
        append(' ')
        append(rcode?.let(DnsTypes::rcodeName) ?: "no response")
        if (answers.isNotEmpty()) append(" · ").append(answers.joinToString(", ", limit = 3))
    },
    blocked = blocked,
)

fun HttpEvent.toFeedItem(): FeedItem = FeedItem(
    id = id,
    type = EventType.HTTP,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    title = "$method ${host.orEmpty()}$path",
    subtitle = listOfNotNull(status?.toString() ?: "no response", contentType).joinToString(" · "),
)

fun TlsEvent.toFeedItem(): FeedItem = FeedItem(
    id = id,
    type = EventType.TLS,
    sessionId = sessionId,
    tsMicros = tsMicros,
    clientIp = clientIp,
    title = sni ?: "(no SNI) $serverIp",
    subtitle = listOf(tlsVersion, alpn.joinToString(",").ifEmpty { "no ALPN" }, "$serverIp:$port").joinToString(" · "),
)

// Human names for the DNS codes the UI shows.
object DnsTypes {
    const val A = 1
    const val NS = 2
    const val CNAME = 5
    const val SOA = 6
    const val PTR = 12
    const val MX = 15
    const val TXT = 16
    const val AAAA = 28
    const val SRV = 33
    const val SVCB = 64
    const val HTTPS = 65
    const val ANY = 255

    private val NAMES = mapOf(
        A to "A",
        NS to "NS",
        CNAME to "CNAME",
        SOA to "SOA",
        PTR to "PTR",
        MX to "MX",
        TXT to "TXT",
        AAAA to "AAAA",
        SRV to "SRV",
        SVCB to "SVCB",
        HTTPS to "HTTPS",
        ANY to "ANY",
    )
    private val RCODES = listOf("NOERROR", "FORMERR", "SERVFAIL", "NXDOMAIN", "NOTIMP", "REFUSED")

    fun name(type: Int): String = NAMES[type] ?: "TYPE$type"

    fun rcodeName(rcode: Int): String = RCODES.getOrNull(rcode) ?: "RCODE$rcode"
}
