package com.hotspothelper.parser

import com.hotspothelper.parser.fixtures.AnalyzerHarness
import com.hotspothelper.parser.fixtures.PcapBuilder
import com.hotspothelper.parser.fixtures.PcapBuilder.ACK
import com.hotspothelper.parser.fixtures.PcapBuilder.FIN
import com.hotspothelper.parser.fixtures.PcapBuilder.SYN
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HttpTest {
    private val client = "192.168.43.50"
    private val server = "203.0.113.10"

    private inner class Conn(val h: AnalyzerHarness = AnalyzerHarness(), val cport: Int = 50000) {
        var cseq = 1000L
        var sseq = 9000L

        init {
            h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(cport, 80, cseq++, SYN)))
            h.feed(PcapBuilder.v4Frame(server, client, 6, PcapBuilder.tcp(80, cport, sseq++, SYN or ACK)))
        }

        fun up(text: String, snaplen: Int = Int.MAX_VALUE) = up(text.toByteArray(), snaplen)

        fun up(bytes: ByteArray, snaplen: Int = Int.MAX_VALUE) {
            h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(cport, 80, cseq, ACK, bytes)), snaplen = snaplen)
            cseq += bytes.size
        }

        fun down(text: String, flags: Int = ACK) {
            val bytes = text.toByteArray()
            h.feed(PcapBuilder.v4Frame(server, client, 6, PcapBuilder.tcp(80, cport, sseq, flags, bytes), srcMac = PcapBuilder.GATEWAY_MAC))
            sseq += bytes.size
        }
    }

    @Test
    fun `request split across segments is joined with its response`() {
        val c = Conn()
        c.up("GET /index.html?q=1 HT")
        c.up("TP/1.1\r\nHost: example.org\r\nUser-Agent: test\r\n\r\n")
        c.down("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: 11\r\n\r\nhello")
        c.down(" world")
        val e = c.h.http.single()
        assertEquals("GET", e.method)
        assertEquals("example.org", e.host)
        assertEquals("/index.html?q=1", e.path)
        assertEquals(200, e.status)
        assertEquals("text/html", e.contentType)
        assertEquals("hello world", e.bodyPreview)
        assertEquals(80, e.port)
        assertEquals("test", e.reqHeaders.first { it.name == "User-Agent" }.value)
    }

    @Test
    fun `pipelined requests pair with responses in order, including chunked and HEAD`() {
        val c = Conn()
        c.up(
            "GET /a HTTP/1.1\r\nHost: h\r\n\r\n" +
                "HEAD /b HTTP/1.1\r\nHost: h\r\n\r\n" +
                "POST /c HTTP/1.1\r\nHost: h\r\nContent-Length: 3\r\n\r\nabc",
        )
        c.down(
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Type: application/json\r\n\r\n4\r\n{\"a\"\r\n3\r\n:1}\r\n0\r\n\r\n",
        )
        c.down("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n")
        c.down("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 201 Created\r\nContent-Length: 2\r\nContent-Type: text/plain\r\n\r\nok")
        val (a, b, post) = c.h.http
        assertEquals("/a", a.path)
        assertEquals("{\"a\":1}", a.bodyPreview)
        assertEquals("HEAD", b.method)
        assertEquals(200, b.status)
        assertNull(b.bodyPreview)
        assertEquals(201, post.status)
        assertEquals("ok", post.bodyPreview)
    }

    @Test
    fun `out of order segments are reordered`() {
        val h = AnalyzerHarness()
        val p1 = "GET /x HTTP/1.1\r\n".toByteArray()
        val p2 = "Host: ooo.example\r\n\r\n".toByteArray()
        h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(50001, 80, 1, SYN)))
        h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(50001, 80, 2L + p1.size, ACK, p2)))
        h.feed(PcapBuilder.v4Frame(client, server, 6, PcapBuilder.tcp(50001, 80, 2, ACK, p1)))
        h.feed(PcapBuilder.v4Frame(server, client, 6, PcapBuilder.tcp(80, 50001, 70, SYN or ACK)))
        h.feed(
            PcapBuilder.v4Frame(
                server,
                client,
                6,
                PcapBuilder.tcp(80, 50001, 71, ACK, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()),
            ),
        )
        val e = h.http.single()
        assertEquals("ooo.example", e.host)
        assertEquals(404, e.status)
    }

    @Test
    fun `body until close completes on server fin and request without response is flushed`() {
        val c = Conn()
        c.up("GET /stream HTTP/1.0\r\nHost: legacy\r\n\r\n")
        c.down("HTTP/1.0 200 OK\r\nContent-Type: text/plain\r\n\r\npart one ")
        c.down("part two", flags = ACK or FIN)
        assertEquals("part one part two", c.h.http.single().bodyPreview)

        val other = Conn(cport = 50010)
        other.up("GET /never HTTP/1.1\r\nHost: slow\r\n\r\n")
        other.h.finish()
        assertNull(other.h.http.single().status)
    }

    @Test
    fun `headers-only snaplen still yields the request line and early headers`() {
        val c = Conn()
        val request = "GET /truncated/path HTTP/1.1\r\nHost: short.example\r\nAccept: */*\r\n" + "X-Long: " + "y".repeat(800) + "\r\n\r\n"
        c.up(request, snaplen = 256)
        c.h.finish()
        val e = c.h.http.single()
        assertEquals("/truncated/path", e.path)
        assertEquals("short.example", e.host)
        assertTrue(e.reqHeaders.none { it.name == "X-Long" })
    }

    @Test
    fun `preview is capped at 4 KB and gzip is inflated`() {
        val c = Conn()
        c.up("GET /big HTTP/1.1\r\nHost: h\r\n\r\nGET /gz HTTP/1.1\r\nHost: h\r\n\r\n")
        val big = "z".repeat(10_000)
        c.down("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${big.length}\r\n\r\n$big")
        val gz = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.GZIPOutputStream(out).use { it.write("compressed text".toByteArray()) }
        }.toByteArray()
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Encoding: gzip\r\nContent-Length: ${gz.size}\r\n\r\n"
        val bytes = head.toByteArray() + gz
        c.h.feed(PcapBuilder.v4Frame(server, client, 6, PcapBuilder.tcp(80, c.cport, c.sseq, ACK, bytes)))
        val (first, second) = c.h.http
        assertEquals(4096, first.bodyPreview!!.length)
        assertEquals("compressed text", second.bodyPreview)
    }
}
