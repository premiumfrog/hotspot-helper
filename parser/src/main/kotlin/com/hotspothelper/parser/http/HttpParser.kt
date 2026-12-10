package com.hotspothelper.parser.http

import com.hotspothelper.core.model.event.HttpHeader
import com.hotspothelper.parser.tcp.StreamChunk
import java.io.ByteArrayOutputStream

// A request head as seen on the wire.
// @param truncated Boolean - headers were cut short by a gap (e.g. headers-only snaplen)
data class HttpRequestHead(
    val method: String,
    val target: String,
    val version: String,
    val headers: List<HttpHeader>,
    val truncated: Boolean,
)

data class HttpResponseHead(val version: String, val status: Int, val headers: List<HttpHeader>)

// A complete response with up to PREVIEW_LIMIT body bytes.
data class HttpResponse(val head: HttpResponseHead, val bodyPreview: ByteArray, val complete: Boolean)

// Incremental parser for one direction of an HTTP/1.x connection.
// Handles split segments, pipelining, chunked and length-delimited bodies, and resyncs after gaps.
// @param isRequestSide Boolean - true for client-to-server bytes
class HttpStreamParser(private val isRequestSide: Boolean) {
    private enum class State {
        HEAD,
        BODY_LENGTH,
        BODY_CHUNK_SIZE,
        BODY_CHUNK_DATA,
        BODY_CHUNK_CRLF,
        BODY_TRAILERS,
        BODY_UNTIL_CLOSE,
        RESYNC,
    }

    private var state = State.HEAD
    private val head = ByteArrayOutputStream()
    private var remainingBody = 0L
    private var currentResponse: HttpResponseHead? = null
    private val preview = ByteArrayOutputStream()
    private var previewEmitted = false
    private var lineBuffer = ByteArrayOutputStream()

    // Supplies whether the response at the head of the queue answers a HEAD request.
    var pendingRequestIsHead: () -> Boolean = { false }

    private val requests = ArrayList<HttpRequestHead>()
    private val responses = ArrayList<HttpResponse>()

    // Feeds stream data; returns requests or responses completed by it.
    fun feed(chunk: StreamChunk): List<Any> {
        when (chunk) {
            StreamChunk.Gap -> onGap()
            is StreamChunk.Data -> consume(chunk.bytes, 0)
        }
        val out = ArrayList<Any>(requests.size + responses.size)
        out.addAll(requests)
        out.addAll(responses)
        requests.clear()
        responses.clear()
        return out
    }

    // Connection closed: completes a body delimited by close and returns it.
    fun close(): HttpResponse? {
        val response = currentResponse ?: return null
        currentResponse = null
        if (previewEmitted) return null
        return HttpResponse(response, preview.toByteArray(), state == State.BODY_UNTIL_CLOSE)
    }

    private fun onGap() {
        if (state == State.HEAD && head.size() > 0 && isRequestSide) {
            // A cut-off head (short snaplen) still carries the request line and early headers.
            parseRequestHead(head.toByteArray(), truncated = true)?.let { requests += it }
        }
        if (currentResponse != null && !previewEmitted) {
            responses += HttpResponse(currentResponse!!, preview.toByteArray(), complete = false)
        }
        currentResponse = null
        resetMessage()
        state = State.RESYNC
    }

    @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
    private fun consume(bytes: ByteArray, start: Int) {
        var i = start
        while (i < bytes.size) {
            when (state) {
                State.RESYNC -> {
                    val found = findMessageStart(bytes, i) ?: return
                    i = found
                    state = State.HEAD
                }
                State.HEAD -> {
                    val b = bytes[i++]
                    head.write(b.toInt())
                    if (head.size() > MAX_HEAD_BYTES) {
                        resetMessage()
                        state = State.RESYNC
                    } else if (b == LF && endsWithBlankLine()) {
                        onHeadComplete()
                    }
                }
                State.BODY_LENGTH -> {
                    val take = minOf(remainingBody, (bytes.size - i).toLong()).toInt()
                    capture(bytes, i, take)
                    i += take
                    remainingBody -= take
                    if (remainingBody == 0L) finishBody()
                }
                State.BODY_UNTIL_CLOSE -> {
                    capture(bytes, i, bytes.size - i)
                    i = bytes.size
                }
                State.BODY_CHUNK_SIZE, State.BODY_CHUNK_CRLF, State.BODY_TRAILERS -> {
                    val b = bytes[i++]
                    lineBuffer.write(b.toInt())
                    if (lineBuffer.size() > MAX_LINE_BYTES) {
                        resetMessage()
                        state = State.RESYNC
                    } else if (b == LF) {
                        onChunkLine(String(lineBuffer.toByteArray(), Charsets.ISO_8859_1).trim())
                        lineBuffer.reset()
                    }
                }
                State.BODY_CHUNK_DATA -> {
                    val take = minOf(remainingBody, (bytes.size - i).toLong()).toInt()
                    capture(bytes, i, take)
                    i += take
                    remainingBody -= take
                    if (remainingBody == 0L) state = State.BODY_CHUNK_CRLF
                }
            }
        }
    }

    private fun onChunkLine(line: String) {
        when (state) {
            State.BODY_CHUNK_SIZE -> {
                val size = line.substringBefore(';').trim().toLongOrNull(16)
                when {
                    size == null || size < 0 -> {
                        resetMessage()
                        state = State.RESYNC
                    }
                    size == 0L -> state = State.BODY_TRAILERS
                    else -> {
                        remainingBody = size
                        state = State.BODY_CHUNK_DATA
                    }
                }
            }
            State.BODY_CHUNK_CRLF -> state = State.BODY_CHUNK_SIZE
            State.BODY_TRAILERS -> if (line.isEmpty()) finishBody()
            else -> Unit
        }
    }

    private fun onHeadComplete() {
        val bytes = head.toByteArray()
        head.reset()
        if (isRequestSide) {
            val request = parseRequestHead(bytes, truncated = false)
            if (request == null) {
                state = State.RESYNC
                return
            }
            requests += request
            beginBody(request.headers, noBody = false, untilCloseAllowed = false)
        } else {
            val response = parseResponseHead(bytes)
            if (response == null) {
                state = State.RESYNC
                return
            }
            if (response.status in 100..199) {
                // Interim responses carry no body and do not answer the request.
                state = State.HEAD
                return
            }
            currentResponse = response
            previewEmitted = false
            preview.reset()
            val noBody = response.status == 204 || response.status == 304 || pendingRequestIsHead()
            beginBody(response.headers, noBody, untilCloseAllowed = true)
        }
    }

    private fun beginBody(headers: List<HttpHeader>, noBody: Boolean, untilCloseAllowed: Boolean) {
        val chunked = headers.any { it.name.equals("Transfer-Encoding", true) && it.value.contains("chunked", true) }
        val length = headers.lastOrNull { it.name.equals("Content-Length", true) }?.value?.trim()?.toLongOrNull()
        when {
            noBody -> finishBody()
            chunked -> state = State.BODY_CHUNK_SIZE
            length != null && length >= 0 -> {
                remainingBody = length
                if (length == 0L) finishBody() else state = State.BODY_LENGTH
            }
            untilCloseAllowed -> state = State.BODY_UNTIL_CLOSE
            else -> finishBody()
        }
    }

    private fun capture(bytes: ByteArray, offset: Int, count: Int) {
        if (isRequestSide || previewEmitted || count <= 0) return
        val room = PREVIEW_LIMIT - preview.size()
        if (room > 0) preview.write(bytes, offset, minOf(room, count))
        if (preview.size() >= PREVIEW_LIMIT && currentResponse != null) {
            responses += HttpResponse(currentResponse!!, preview.toByteArray(), complete = false)
            previewEmitted = true
        }
    }

    private fun finishBody() {
        if (!isRequestSide) {
            val response = currentResponse
            if (response != null && !previewEmitted) responses += HttpResponse(response, preview.toByteArray(), complete = true)
            currentResponse = null
        }
        resetMessage()
        state = State.HEAD
    }

    private fun resetMessage() {
        head.reset()
        lineBuffer.reset()
        remainingBody = 0
        if (state != State.BODY_UNTIL_CLOSE) preview.reset()
    }

    private fun endsWithBlankLine(): Boolean {
        val size = head.size()
        if (size == 1 || size == 2) {
            // Tolerate stray CRLFs between pipelined messages.
            val bytes = head.toByteArray()
            if (bytes.all { it == CR || it == LF }) head.reset()
            return false
        }
        val bytes = head.toByteArray()
        return (size >= 4 && bytes[size - 4] == CR && bytes[size - 3] == LF && bytes[size - 2] == CR) ||
            (size >= 2 && bytes[size - 2] == LF)
    }

    private fun findMessageStart(bytes: ByteArray, from: Int): Int? {
        var i = from
        while (i < bytes.size) {
            val atLineStart = i == from || bytes[i - 1] == LF
            if (atLineStart && looksLikeStart(bytes, i)) return i
            i++
        }
        return null
    }

    private fun looksLikeStart(bytes: ByteArray, at: Int): Boolean {
        val window = String(bytes, at, minOf(MAX_METHOD + 1, bytes.size - at), Charsets.ISO_8859_1)
        return if (isRequestSide) isRequestStart(window) else window.startsWith("HTTP/1.")
    }

    companion object {
        const val PREVIEW_LIMIT = 4096
        private const val MAX_HEAD_BYTES = 32 * 1024
        private const val MAX_LINE_BYTES = 1024
        private const val MAX_HEADERS = 100
        private const val MAX_METHOD = 8
        private const val CR: Byte = 13
        private const val LF: Byte = 10

        val METHODS = setOf("GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH", "CONNECT", "TRACE")

        // True when the bytes begin with an HTTP method and a space.
        fun isRequestStart(text: String): Boolean = METHODS.any { text.startsWith("$it ") }

        // Parses a request line and headers; partial trailing lines are dropped when truncated.
        fun parseRequestHead(bytes: ByteArray, truncated: Boolean): HttpRequestHead? {
            val lines = splitLines(bytes, dropLastPartial = truncated)
            val requestLine = lines.firstOrNull() ?: return null
            val parts = requestLine.split(' ')
            if (parts.size < 2 || parts[0] !in METHODS) return null
            val version = parts.getOrNull(2)?.takeIf { it.startsWith("HTTP/1.") } ?: if (truncated) "HTTP/1.?" else return null
            return HttpRequestHead(parts[0], sanitize(parts[1]), version, parseHeaders(lines.drop(1)), truncated)
        }

        fun parseResponseHead(bytes: ByteArray): HttpResponseHead? {
            val lines = splitLines(bytes, dropLastPartial = false)
            val statusLine = lines.firstOrNull() ?: return null
            val parts = statusLine.split(' ', limit = 3)
            if (parts.size < 2 || !parts[0].startsWith("HTTP/1.")) return null
            val status = parts[1].toIntOrNull()?.takeIf { it in 100..999 } ?: return null
            return HttpResponseHead(parts[0], status, parseHeaders(lines.drop(1)))
        }

        private fun splitLines(bytes: ByteArray, dropLastPartial: Boolean): List<String> {
            val text = String(bytes, Charsets.ISO_8859_1)
            val raw = text.split('\n')
            val complete = if (dropLastPartial && !text.endsWith('\n')) raw.dropLast(1) else raw
            return complete.map { it.removeSuffix("\r") }.filter { it.isNotEmpty() }
        }

        private fun parseHeaders(lines: List<String>): List<HttpHeader> = lines.asSequence()
            .mapNotNull { line ->
                val colon = line.indexOf(':')
                if (colon <= 0) null else HttpHeader(sanitize(line.substring(0, colon).trim()), sanitize(line.substring(colon + 1).trim()))
            }
            .take(MAX_HEADERS)
            .toList()

        // Strips control characters so header text is safe to show and store.
        private fun sanitize(value: String): String = value.filter { it.code in 0x20..0x7E || it.code >= 0xA0 }.take(8192)
    }
}
