package com.hotspothelper.parser.analyzer

import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.HttpHeader
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.parser.bytes.MalformedPacketException
import com.hotspothelper.parser.dns.DnsCodec
import com.hotspothelper.parser.dns.DnsMessage
import com.hotspothelper.parser.http.HttpRequestHead
import com.hotspothelper.parser.http.HttpResponse
import com.hotspothelper.parser.http.HttpStreamParser
import com.hotspothelper.parser.tcp.StreamChunk
import com.hotspothelper.parser.tcp.TcpStream
import com.hotspothelper.parser.tls.ClientHello
import com.hotspothelper.parser.tls.ClientHelloAccumulator
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

// Callbacks a connection uses to publish what it decodes.
internal interface ConnectionSink {
    fun http(event: HttpEvent)

    fun tls(event: TlsEvent)

    fun dns(flow: FlowKey, upstream: Boolean, message: DnsMessage, ref: PacketRef?)

    fun label(flow: FlowKey, name: String)
}

// State for one TCP connection: two reassembled streams and the protocol detected on them.
internal class TcpConnection(
    private val key: FlowKey,
    private val sessionId: Long,
    private val nextId: () -> Long,
    private val sink: ConnectionSink,
) {
    private enum class Kind { UNKNOWN, HTTP, TLS, DNS, OTHER }

    private data class PendingRequest(val head: HttpRequestHead, val tsMicros: Long, val ref: PacketRef?)

    private val up = TcpStream()
    private val down = TcpStream()
    private var kind = if (key.serverPort == DNS_PORT) Kind.DNS else Kind.UNKNOWN
    private var detectionAttempts = 0
    private var requestParser: HttpStreamParser? = null
    private var responseParser: HttpStreamParser? = null
    private val pendingRequests = ArrayDeque<PendingRequest>()
    private var tls: ClientHelloAccumulator? = null
    private val dnsUp = ByteArrayOutputStream()
    private val dnsDown = ByteArrayOutputStream()
    private var finUp = false
    private var finDown = false

    var lastActivityMicros: Long = 0
        private set

    val closed: Boolean get() = finUp && finDown

    // Feeds one segment's payload in the given direction.
    fun onSegment(
        upstream: Boolean,
        sequence: Long,
        payload: ByteArray,
        declaredLength: Int,
        flags: SegmentFlags,
        tsMicros: Long,
        ref: PacketRef?,
    ) {
        lastActivityMicros = tsMicros
        val stream = if (upstream) up else down
        stream.onSegment(sequence, payload, declaredLength, flags.syn).forEach { chunk ->
            if (upstream) onClientChunk(chunk, tsMicros, ref) else onServerChunk(chunk, ref)
        }
        if (flags.fin || flags.rst) {
            if (upstream) finUp = true else finDown = true
            if (!upstream || flags.rst) responseParser?.close()?.let { emitResponse(it) }
            if (flags.rst) {
                finUp = true
                finDown = true
            }
        }
    }

    // Flushes everything still pending; called on close, eviction and session end.
    fun finish() {
        responseParser?.close()?.let { emitResponse(it) }
        tls?.finish()?.let { emitTls(it, lastActivityMicros, null) }
        tls = null
        while (pendingRequests.isNotEmpty()) emitHttp(pendingRequests.removeFirst(), null)
    }

    // Emits requests that have waited too long for a response.
    fun expireRequests(nowMicros: Long, timeoutMicros: Long) {
        while (pendingRequests.isNotEmpty() && nowMicros - pendingRequests.first().tsMicros > timeoutMicros) {
            emitHttp(pendingRequests.removeFirst(), null)
        }
    }

    private fun onClientChunk(chunk: StreamChunk, tsMicros: Long, ref: PacketRef?) {
        if (kind == Kind.UNKNOWN && chunk is StreamChunk.Data) detect(chunk.bytes)
        when (kind) {
            Kind.HTTP -> requestParser!!.feed(chunk).forEach { item ->
                if (item is HttpRequestHead) pendingRequests.addLast(PendingRequest(item, tsMicros, ref))
            }
            Kind.TLS -> {
                val acc = tls ?: return
                val hello = when (chunk) {
                    is StreamChunk.Data -> acc.feed(chunk.bytes)
                    StreamChunk.Gap -> acc.finish()
                }
                if (hello != null) {
                    emitTls(hello, tsMicros, ref)
                    tls = null
                    kind = Kind.OTHER
                }
            }
            Kind.DNS -> onDnsChunk(chunk, dnsUp, upstream = true, ref = ref)
            else -> Unit
        }
    }

    private fun onServerChunk(chunk: StreamChunk, ref: PacketRef?) {
        if (kind == Kind.UNKNOWN &&
            chunk is StreamChunk.Data &&
            String(chunk.bytes, 0, minOf(8, chunk.bytes.size), Charsets.ISO_8859_1).startsWith("HTTP/1.")
        ) {
            startHttp()
        }
        when (kind) {
            Kind.HTTP -> responseParser!!.feed(chunk).forEach { item -> if (item is HttpResponse) emitResponse(item) }
            Kind.DNS -> onDnsChunk(chunk, dnsDown, upstream = false, ref = ref)
            else -> Unit
        }
    }

    private fun detect(bytes: ByteArray) {
        if (++detectionAttempts > MAX_DETECTION_ATTEMPTS) {
            kind = Kind.OTHER
            return
        }
        if (bytes.size >= 3 && bytes[0].toInt() == 0x16 && bytes[1].toInt() == 0x03) {
            kind = Kind.TLS
            tls = ClientHelloAccumulator()
        } else if (HttpStreamParser.isRequestStart(String(bytes, 0, minOf(9, bytes.size), Charsets.ISO_8859_1))) {
            startHttp()
        }
    }

    private fun startHttp() {
        kind = Kind.HTTP
        requestParser = HttpStreamParser(isRequestSide = true)
        responseParser = HttpStreamParser(isRequestSide = false).also { parser ->
            parser.pendingRequestIsHead = { pendingRequests.firstOrNull()?.head?.method == "HEAD" }
        }
    }

    private fun onDnsChunk(chunk: StreamChunk, buffer: ByteArrayOutputStream, upstream: Boolean, ref: PacketRef?) {
        if (chunk == StreamChunk.Gap) {
            buffer.reset()
            return
        }
        buffer.write((chunk as StreamChunk.Data).bytes)
        if (buffer.size() > MAX_DNS_TCP_BUFFER) {
            buffer.reset()
            return
        }
        val data = buffer.toByteArray()
        var offset = 0
        while (data.size - offset >= 2) {
            val length = (data[offset].toInt() and 0xFF shl 8) or (data[offset + 1].toInt() and 0xFF)
            if (data.size - offset - 2 < length) break
            try {
                sink.dns(key, upstream, DnsCodec.decode(data, offset + 2, length), ref)
            } catch (_: MalformedPacketException) {
                // One bad message does not poison the rest of the stream.
            }
            offset += 2 + length
        }
        buffer.reset()
        buffer.write(data, offset, data.size - offset)
    }

    private fun emitResponse(response: HttpResponse) {
        val request = pendingRequests.removeFirstOrNull() ?: return
        emitHttp(request, response)
    }

    private fun emitHttp(request: PendingRequest, response: HttpResponse?) {
        val head = request.head
        val hostHeader = head.headers.firstOrNull { it.name.equals("Host", true) }?.value
        val (absoluteHost, path) = splitTarget(head.target)
        val host = hostHeader ?: absoluteHost
        host?.let { sink.label(key, it.substringBefore(':')) }
        val respHeaders = response?.head?.headers.orEmpty()
        val contentType = respHeaders.firstOrNull { it.name.equals("Content-Type", true) }?.value
        sink.http(
            HttpEvent(
                id = nextId(),
                sessionId = sessionId,
                tsMicros = request.tsMicros,
                clientIp = key.client.toCanonicalString(),
                serverIp = key.server.toCanonicalString(),
                port = key.serverPort,
                method = head.method,
                host = host,
                path = path,
                status = response?.head?.status,
                reqHeaders = head.headers,
                respHeaders = respHeaders,
                contentType = contentType,
                bodyPreview = response?.let { BodyPreview.render(it.bodyPreview, respHeaders, contentType) },
                ref = request.ref,
            ),
        )
    }

    private fun emitTls(hello: ClientHello, tsMicros: Long, ref: PacketRef?) {
        hello.sni?.let { sink.label(key, it) }
        sink.tls(
            TlsEvent(
                id = nextId(),
                sessionId = sessionId,
                tsMicros = tsMicros,
                clientIp = key.client.toCanonicalString(),
                serverIp = key.server.toCanonicalString(),
                port = key.serverPort,
                sni = hello.sni,
                alpn = hello.alpn,
                tlsVersion = hello.versionName + if (hello.hasEncryptedClientHello) " (ECH)" else "",
                ref = ref,
            ),
        )
    }

    data class SegmentFlags(val syn: Boolean, val fin: Boolean, val rst: Boolean)

    private companion object {
        const val DNS_PORT = 53
        const val MAX_DETECTION_ATTEMPTS = 8
        const val MAX_DNS_TCP_BUFFER = 70_000

        // Absolute-form targets (proxies) carry the host; origin-form targets are paths.
        fun splitTarget(target: String): Pair<String?, String> {
            val lower = target.lowercase()
            val scheme = listOf("http://", "https://").firstOrNull { lower.startsWith(it) } ?: return null to target
            val rest = target.substring(scheme.length)
            val slash = rest.indexOf('/')
            return if (slash < 0) rest to "/" else rest.substring(0, slash) to rest.substring(slash)
        }
    }
}

// Turns raw response body bytes into a readable preview string.
internal object BodyPreview {
    private val TEXTUAL = listOf("text/", "json", "xml", "javascript", "x-www-form-urlencoded", "html", "csv", "yaml")

    // @param bytes ByteArray - up to 4 KB of the body as sent
    fun render(bytes: ByteArray, headers: List<HttpHeader>, contentType: String?): String? {
        if (bytes.isEmpty()) return null
        val encoding = headers.firstOrNull { it.name.equals("Content-Encoding", true) }?.value?.lowercase()
        val decoded = if (encoding == "gzip") gunzipPrefix(bytes) ?: return "[gzip body, ${bytes.size} bytes captured]" else bytes
        val textual = contentType?.lowercase()?.let { ct -> TEXTUAL.any { it in ct } } ?: looksTextual(decoded)
        if (!textual) return "[binary body, ${decoded.size} bytes captured]"
        return String(decoded, Charsets.UTF_8).take(HttpStreamParser.PREVIEW_LIMIT)
    }

    private fun looksTextual(bytes: ByteArray): Boolean =
        bytes.take(512).count {
            val c = it.toInt() and 0xFF
            c < 0x09 || c in 0x0E..0x1F
        } == 0

    // Inflates as much of a possibly cut-off gzip body as possible.
    private fun gunzipPrefix(bytes: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val buffer = ByteArray(1024)
                while (out.size() < HttpStreamParser.PREVIEW_LIMIT) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, minOf(n, HttpStreamParser.PREVIEW_LIMIT - out.size()))
                }
            }
        } catch (_: IOException) {
            // A truncated stream ends here; keep what was inflated.
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }
}
