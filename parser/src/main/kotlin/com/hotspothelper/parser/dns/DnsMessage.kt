package com.hotspothelper.parser.dns

import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.parser.bytes.ByteCursor
import com.hotspothelper.parser.bytes.MalformedPacketException

data class DnsQuestion(val name: String, val type: Int, val qclass: Int)

// One resource record; rdata stays raw so callers decide how much to decode.
data class DnsRecord(val name: String, val type: Int, val rclass: Int, val ttl: Long, val rdata: ByteArray, val text: String) {
    override fun equals(other: Any?): Boolean =
        other is DnsRecord && name == other.name && type == other.type && ttl == other.ttl && rdata.contentEquals(other.rdata)

    override fun hashCode(): Int = (name.hashCode() * 31 + type) * 31 + rdata.contentHashCode()
}

// A decoded DNS message header, questions and answers.
data class DnsMessage(
    val id: Int,
    val isResponse: Boolean,
    val opcode: Int,
    val flags: Int,
    val rcode: Int,
    val questions: List<DnsQuestion>,
    val answers: List<DnsRecord>,
) {
    val recursionDesired: Boolean get() = flags and 0x0100 != 0
}

// Wire-format DNS decoder with compression pointer support.
// Shared by the passive parser and the block-mode resolver so both read names identically.
object DnsCodec {
    private const val MAX_NAME_LENGTH = 255
    private const val MAX_POINTER_JUMPS = 32
    private const val MAX_QUESTIONS = 8
    private const val MAX_ANSWERS = 64

    // Decodes a full message; throws MalformedPacketException on bad input.
    // @param data ByteArray - message bytes (no TCP length prefix)
    fun decode(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): DnsMessage {
        val c = ByteCursor(data, offset, offset + length)
        val id = c.u16()
        val flags = c.u16()
        val qd = c.u16()
        val an = c.u16()
        c.skip(4)
        if (qd > MAX_QUESTIONS) throw MalformedPacketException("too many questions")
        val questions = List(qd) {
            val name = readName(c, offset)
            DnsQuestion(name, c.u16(), c.u16())
        }
        val answers = ArrayList<DnsRecord>(minOf(an, MAX_ANSWERS))
        repeat(minOf(an, MAX_ANSWERS)) {
            val name = readName(c, offset)
            val type = c.u16()
            val rclass = c.u16()
            val ttl = c.u32()
            val rdLength = c.u16()
            val rdStart = c.position
            val rdata = c.bytes(rdLength)
            answers += DnsRecord(name, type, rclass, ttl, rdata, describe(type, data, rdStart, rdLength, offset))
        }
        return DnsMessage(
            id = id,
            isResponse = flags and 0x8000 != 0,
            opcode = (flags ushr 11) and 0x0F,
            flags = flags,
            rcode = flags and 0x0F,
            questions = questions,
            answers = answers,
        )
    }

    // Reads a possibly compressed name; message offsets are relative to messageStart.
    internal fun readName(c: ByteCursor, messageStart: Int): String {
        val labels = StringBuilder()
        var cursor = c
        var jumps = 0
        var length = 0
        while (true) {
            val len = cursor.u8()
            when {
                len == 0 -> break
                len and 0xC0 == 0xC0 -> {
                    val pointer = ((len and 0x3F) shl 8) or cursor.u8()
                    if (++jumps > MAX_POINTER_JUMPS) throw MalformedPacketException("DNS pointer loop")
                    val target = messageStart + pointer
                    // Pointers must lead strictly backwards relative to where the jump started.
                    if (target >= cursor.position - 2) throw MalformedPacketException("DNS forward pointer")
                    val next = ByteCursor(c.data, messageStart, c.limit)
                    next.seek(target)
                    cursor = next
                }
                len and 0xC0 != 0 -> throw MalformedPacketException("DNS reserved label type")
                else -> {
                    length += len + 1
                    if (length > MAX_NAME_LENGTH) throw MalformedPacketException("DNS name too long")
                    val bytes = cursor.bytes(len)
                    if (labels.isNotEmpty()) labels.append('.')
                    for (b in bytes) appendLabelChar(labels, b.toInt() and 0xFF)
                }
            }
        }
        return if (labels.isEmpty()) "." else labels.toString()
    }

    private fun appendLabelChar(out: StringBuilder, ch: Int) {
        if (ch in 0x21..0x7E && ch != '.'.code && ch != '\\'.code) {
            out.append(ch.toChar().lowercaseChar())
        } else {
            out.append('\\').append(ch.toString().padStart(3, '0'))
        }
    }

    // Short text for one record, used in the feed and the detail screen.
    private fun describe(type: Int, data: ByteArray, start: Int, length: Int, messageStart: Int): String = try {
        val c = ByteCursor(data, start, start + length)
        when (type) {
            DnsTypes.A -> IpAddress.fromBytes(c.bytes(4), 0, 4)!!.toCanonicalString()
            DnsTypes.AAAA -> IpAddress.fromBytes(c.bytes(16), 0, 16)!!.toCanonicalString()
            DnsTypes.CNAME, DnsTypes.NS, DnsTypes.PTR -> "${DnsTypes.name(type)} ${readName(c, messageStart)}"
            DnsTypes.MX -> "MX ${c.u16()} ${readName(c, messageStart)}"
            DnsTypes.TXT -> "TXT ${readCharacterStrings(c).joinToString(" ") { "\"$it\"" }}"
            DnsTypes.HTTPS, DnsTypes.SVCB -> describeSvcb(type, c, messageStart)
            else -> "${DnsTypes.name(type)} ($length bytes)"
        }
    } catch (e: MalformedPacketException) {
        "${DnsTypes.name(type)} (malformed: ${e.message})"
    }

    private fun readCharacterStrings(c: ByteCursor): List<String> {
        val out = ArrayList<String>()
        while (c.remaining > 0 && out.size < 16) {
            val len = c.u8()
            out += String(c.bytes(len), Charsets.ISO_8859_1).map { if (it.code in 0x20..0x7E) it else '?' }.joinToString("")
        }
        return out
    }

    private fun describeSvcb(type: Int, c: ByteCursor, messageStart: Int): String {
        val priority = c.u16()
        val target = readName(c, messageStart)
        val params = ArrayList<String>()
        while (c.remaining >= 4 && params.size < 16) {
            val key = c.u16()
            val value = c.slice(c.u16())
            params += when (key) {
                1 -> "alpn=" + readCharacterStrings(value).joinToString(",")
                3 -> "port=${value.u16()}"
                4 -> "ipv4hint=" + List(value.remaining / 4) { IpAddress.fromBytes(value.bytes(4), 0, 4) }.joinToString(",")
                5 -> "ech"
                6 -> "ipv6hint=" + List(value.remaining / 16) { IpAddress.fromBytes(value.bytes(16), 0, 16) }.joinToString(",")
                else -> "key$key"
            }
        }
        return "${DnsTypes.name(type)} $priority $target ${params.joinToString(" ")}".trimEnd()
    }
}
