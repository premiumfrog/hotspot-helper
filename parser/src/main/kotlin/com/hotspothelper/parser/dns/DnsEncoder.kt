package com.hotspothelper.parser.dns

import com.hotspothelper.core.model.net.IpAddress
import java.io.ByteArrayOutputStream

// Builds DNS wire-format messages without compression.
// The block-mode resolver uses it for synthesized answers; tests use it for fixtures.
object DnsEncoder {
    // A record to place in the answer section.
    data class Answer(val name: String, val type: Int, val ttl: Long, val rdata: ByteArray)

    // @param id Int - transaction id to echo
    // @param flags Int - full 16-bit flags word, including QR and RCODE
    fun encode(id: Int, flags: Int, questions: List<DnsQuestion>, answers: List<Answer> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream(512)
        out.u16(id)
        out.u16(flags)
        out.u16(questions.size)
        out.u16(answers.size)
        out.u16(0)
        out.u16(0)
        questions.forEach { q ->
            out.write(encodeName(q.name))
            out.u16(q.type)
            out.u16(q.qclass)
        }
        answers.forEach { a ->
            out.write(encodeName(a.name))
            out.u16(a.type)
            out.u16(1)
            out.u32(a.ttl)
            out.u16(a.rdata.size)
            out.write(a.rdata)
        }
        return out.toByteArray()
    }

    // Encodes a dotted name; escaped label bytes from DnsCodec are not expected here.
    fun encodeName(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        name.trimEnd('.').split('.').filter { it.isNotEmpty() }.forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63) { "label length ${bytes.size}" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        return out.toByteArray()
    }

    fun addressRdata(address: IpAddress): ByteArray = address.bytes

    // Builds a response flags word: QR set, RD copied, RA set, given RCODE.
    fun responseFlags(query: DnsMessage, rcode: Int): Int = 0x8000 or (query.opcode shl 11) or
        (query.flags and 0x0100) or 0x0080 or (rcode and 0x0F)

    private fun ByteArrayOutputStream.u16(v: Int) {
        write(v ushr 8 and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.u32(v: Long) {
        u16((v ushr 16).toInt() and 0xFFFF)
        u16(v.toInt() and 0xFFFF)
    }
}
