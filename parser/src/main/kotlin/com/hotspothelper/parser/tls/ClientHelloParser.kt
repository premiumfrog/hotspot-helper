package com.hotspothelper.parser.tls

import com.hotspothelper.parser.bytes.ByteCursor
import com.hotspothelper.parser.bytes.MalformedPacketException
import java.io.ByteArrayOutputStream

// Hostname and protocol details offered in a ClientHello.
// @param complete Boolean - false when the hello was cut short and fields may be missing
data class ClientHello(
    val sni: String?,
    val alpn: List<String>,
    val version: Int,
    val hasEncryptedClientHello: Boolean,
    val complete: Boolean,
) {
    val versionName: String get() = versionName(version)

    companion object {
        fun versionName(version: Int): String = when (version) {
            0x0304 -> "TLS 1.3"
            0x0303 -> "TLS 1.2"
            0x0302 -> "TLS 1.1"
            0x0301 -> "TLS 1.0"
            0x0300 -> "SSL 3.0"
            else -> "TLS 0x%04x".format(version)
        }
    }
}

// Collects client-to-server TLS records until the first handshake message is whole, then decodes it.
// ClientHellos with post-quantum key shares often exceed one TCP segment and even one record.
class ClientHelloAccumulator {
    private val handshake = ByteArrayOutputStream()
    private val recordBuffer = ByteArrayOutputStream()
    private var done = false

    // Feeds stream bytes; returns the hello once complete, or null.
    fun feed(bytes: ByteArray): ClientHello? {
        if (done) return null
        recordBuffer.write(bytes)
        if (recordBuffer.size() > MAX_BUFFER) return finish(lenient = true)
        val data = recordBuffer.toByteArray()
        var offset = 0
        while (data.size - offset >= 5) {
            val type = data[offset].toInt() and 0xFF
            if (type != HANDSHAKE_RECORD) return finish(lenient = true)
            val length = ByteCursor.readU16(data, offset + 3)
            if (data.size - offset - 5 < length) break
            handshake.write(data, offset + 5, length)
            offset += 5 + length
            val hello = tryDecode(lenient = false)
            if (hello != null) return hello.also { done = true }
        }
        recordBuffer.reset()
        recordBuffer.write(data, offset, data.size - offset)
        return null
    }

    // Stream gap or close: decode whatever arrived, accepting a cut-off hello.
    fun finish(lenient: Boolean = true): ClientHello? {
        if (done) return null
        done = true
        if (recordBuffer.size() >= 5) {
            val data = recordBuffer.toByteArray()
            handshake.write(data, 5, data.size - 5)
        }
        return tryDecode(lenient)
    }

    private fun tryDecode(lenient: Boolean): ClientHello? {
        val bytes = handshake.toByteArray()
        if (bytes.size < 4) return null
        if (bytes[0].toInt() != CLIENT_HELLO) return null
        val length = (bytes[1].toInt() and 0xFF shl 16) or (bytes[2].toInt() and 0xFF shl 8) or (bytes[3].toInt() and 0xFF)
        val whole = bytes.size - 4 >= length
        if (!whole && !lenient) return null
        return ClientHelloParser.parseBody(bytes, 4, minOf(length, bytes.size - 4), complete = whole)
    }

    private companion object {
        const val HANDSHAKE_RECORD = 22
        const val CLIENT_HELLO = 1
        const val MAX_BUFFER = 64 * 1024
    }
}

// Decodes a ClientHello body; tolerant of truncation so a short snaplen still yields the SNI.
object ClientHelloParser {
    private const val EXT_SNI = 0
    private const val EXT_ALPN = 16
    private const val EXT_SUPPORTED_VERSIONS = 43
    private const val EXT_ECH = 0xFE0D

    // @param complete Boolean - whether the declared body length was fully available
    fun parseBody(bytes: ByteArray, offset: Int, length: Int, complete: Boolean): ClientHello? {
        val c = ByteCursor(bytes, offset, offset + length)
        var legacyVersion = 0
        var sni: String? = null
        val alpn = ArrayList<String>()
        var bestVersion = 0
        var ech = false
        try {
            legacyVersion = c.u16()
            c.skip(32)
            c.skip(c.u8())
            c.skip(c.u16())
            c.skip(c.u8())
            val extensions = c.slice(minOf(c.u16(), c.remaining))
            while (extensions.remaining >= 4) {
                val type = extensions.u16()
                val extLength = extensions.u16()
                val ext = extensions.slice(minOf(extLength, extensions.remaining))
                when (type) {
                    EXT_SNI -> sni = readSni(ext)
                    EXT_ALPN -> readAlpn(ext, alpn)
                    EXT_SUPPORTED_VERSIONS -> bestVersion = readVersions(ext)
                    EXT_ECH -> ech = true
                }
            }
        } catch (e: MalformedPacketException) {
            if (complete) return null
        }
        if (legacyVersion == 0) return null
        return ClientHello(sni, alpn, if (bestVersion != 0) bestVersion else legacyVersion, ech, complete)
    }

    private fun readSni(ext: ByteCursor): String? {
        val list = ext.slice(minOf(ext.u16(), ext.remaining))
        while (list.remaining >= 3) {
            val nameType = list.u8()
            val name = list.bytes(list.u16())
            if (nameType == 0) return validHostname(name)
        }
        return null
    }

    private fun readAlpn(ext: ByteCursor, out: MutableList<String>) {
        val list = ext.slice(minOf(ext.u16(), ext.remaining))
        while (list.remaining > 0 && out.size < 16) {
            val proto = list.bytes(list.u8())
            out += String(proto, Charsets.ISO_8859_1).filter { it.code in 0x21..0x7E }
        }
    }

    private fun readVersions(ext: ByteCursor): Int {
        var best = 0
        val count = ext.u8() / 2
        repeat(count) {
            val v = ext.u16()
            val grease = v and 0x0F0F == 0x0A0A
            if (!grease && v in 0x0300..0x03FF && v > best) best = v
        }
        return best
    }

    private fun validHostname(bytes: ByteArray): String? {
        if (bytes.isEmpty() || bytes.size > 255) return null
        if (bytes.any {
                val ch = it.toInt() and 0xFF
                ch !in 0x21..0x7E
            }
        ) {
            return null
        }
        return String(bytes, Charsets.US_ASCII).lowercase().trimEnd('.')
    }
}
