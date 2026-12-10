package com.hotspothelper.parser.fixtures

import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.parser.dns.DnsEncoder
import com.hotspothelper.parser.dns.DnsQuestion
import com.hotspothelper.parser.pcap.LinkType
import com.hotspothelper.parser.pcap.PcapFormat
import com.hotspothelper.parser.pcap.PcapRecord
import java.io.ByteArrayOutputStream

// Builds packets byte by byte so every parser fixture is generated in code.
// Checksums are left zero: the parser never validates them, matching offloaded captures.
object PcapBuilder {
    const val CLIENT_MAC = "02:11:22:33:44:55"
    const val GATEWAY_MAC = "a4:00:00:00:00:01"

    class Bytes {
        private val out = ByteArrayOutputStream()

        fun u8(v: Int) = apply { out.write(v and 0xFF) }

        fun u16(v: Int) = apply { u8(v ushr 8).u8(v) }

        fun u32(v: Long) = apply { u16((v ushr 16).toInt()).u16(v.toInt()) }

        fun raw(b: ByteArray) = apply { out.write(b) }

        fun ascii(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))

        fun build(): ByteArray = out.toByteArray()
    }

    fun mac(text: String): ByteArray = text.split(':').map { it.toInt(16).toByte() }.toByteArray()

    fun ethernet(payload: ByteArray, etherType: Int, src: String = CLIENT_MAC, dst: String = GATEWAY_MAC): ByteArray =
        Bytes().raw(mac(dst)).raw(mac(src)).u16(etherType).raw(payload).build()

    // IPv4 header plus payload; fragment offset is in bytes and must be a multiple of 8.
    fun ipv4(
        src: String,
        dst: String,
        protocol: Int,
        payload: ByteArray,
        id: Int = 1,
        fragmentOffset: Int = 0,
        moreFragments: Boolean = false,
        totalLengthOverride: Int? = null,
    ): ByteArray {
        val flags = (if (moreFragments) 0x2000 else 0) or (fragmentOffset / 8)
        return Bytes()
            .u8(0x45).u8(0)
            .u16(totalLengthOverride ?: (20 + payload.size))
            .u16(id).u16(flags)
            .u8(64).u8(protocol).u16(0)
            .raw(IpAddress.parse(src)!!.bytes).raw(IpAddress.parse(dst)!!.bytes)
            .raw(payload).build()
    }

    // IPv6 header; when fragment is set a fragment extension header is inserted.
    fun ipv6(src: String, dst: String, nextHeader: Int, payload: ByteArray, fragment: Triple<Long, Int, Boolean>? = null): ByteArray {
        val body = if (fragment == null) {
            payload
        } else {
            val (id, offset, more) = fragment
            Bytes().u8(nextHeader).u8(0).u16(offset or (if (more) 1 else 0)).u32(id).raw(payload).build()
        }
        return Bytes()
            .u32(0x60000000L)
            .u16(body.size).u8(if (fragment == null) nextHeader else 44).u8(64)
            .raw(IpAddress.parse(src)!!.bytes).raw(IpAddress.parse(dst)!!.bytes)
            .raw(body).build()
    }

    fun udp(sp: Int, dp: Int, payload: ByteArray): ByteArray =
        Bytes().u16(sp).u16(dp).u16(8 + payload.size).u16(0).raw(payload).build()

    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10

    fun tcp(sp: Int, dp: Int, seq: Long, flags: Int, payload: ByteArray = ByteArray(0)): ByteArray =
        Bytes().u16(sp).u16(dp).u32(seq).u32(0).u16((5 shl 12) or flags).u16(65535).u16(0).u16(0).raw(payload).build()

    fun v4Frame(src: String, dst: String, protocol: Int, l4: ByteArray, srcMac: String = CLIENT_MAC): ByteArray =
        ethernet(ipv4(src, dst, protocol, l4), 0x0800, src = srcMac)

    fun v6Frame(src: String, dst: String, protocol: Int, l4: ByteArray): ByteArray =
        ethernet(ipv6(src, dst, protocol, l4), 0x86DD)

    // Record with optional snaplen truncation.
    fun record(frame: ByteArray, tsMicros: Long, snaplen: Int = Int.MAX_VALUE, linkType: Int = LinkType.ETHERNET): PcapRecord =
        PcapRecord(tsMicros, frame.size, frame.copyOf(minOf(snaplen, frame.size)), linkType)

    fun pcapFile(records: List<PcapRecord>, snaplen: Int = 262_144): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(PcapFormat.encodeGlobalHeader(snaplen, LinkType.ETHERNET))
        records.forEach { PcapFormat.writeRecord(out, it) }
        return out.toByteArray()
    }

    fun dnsQuery(id: Int, name: String, type: Int): ByteArray =
        DnsEncoder.encode(id, 0x0100, listOf(DnsQuestion(name, type, 1)))

    // Response whose answers use a compression pointer back to the question name (offset 12).
    fun dnsResponseCompressed(id: Int, name: String, type: Int, rcode: Int, rdatas: List<ByteArray>): ByteArray {
        val b = Bytes().u16(id).u16(0x8180 or rcode).u16(1).u16(rdatas.size).u16(0).u16(0)
            .raw(DnsEncoder.encodeName(name)).u16(type).u16(1)
        rdatas.forEach { rdata -> b.u16(0xC00C).u16(type).u16(1).u32(300).u16(rdata.size).raw(rdata) }
        return b.build()
    }

    fun tcpDnsFrame(message: ByteArray): ByteArray = Bytes().u16(message.size).raw(message).build()

    // TLS record containing a ClientHello with the given SNI, ALPN list and supported_versions.
    fun clientHello(sni: String?, alpn: List<String> = listOf("h2", "http/1.1"), tls13: Boolean = true, padding: Int = 0): ByteArray {
        val extensions = Bytes()
        if (sni != null) {
            val name = sni.toByteArray()
            extensions.u16(0).u16(name.size + 5).u16(name.size + 3).u8(0).u16(name.size).raw(name)
        }
        if (alpn.isNotEmpty()) {
            val list = Bytes().apply { alpn.forEach { u8(it.length).ascii(it) } }.build()
            extensions.u16(16).u16(list.size + 2).u16(list.size).raw(list)
        }
        if (tls13) extensions.u16(43).u16(5).u8(4).u16(0x0A0A).u16(0x0304)
        if (padding > 0) extensions.u16(21).u16(padding).raw(ByteArray(padding))
        val ext = extensions.build()
        val body = Bytes()
            .u16(0x0303).raw(ByteArray(32) { it.toByte() })
            .u8(0)
            .u16(4).u16(0x1301).u16(0xC02F)
            .u8(1).u8(0)
            .u16(ext.size).raw(ext).build()
        val handshake = Bytes().u8(1).u8(body.size ushr 16).u16(body.size and 0xFFFF).raw(body).build()
        return Bytes().u8(22).u16(0x0301).u16(handshake.size).raw(handshake).build()
    }
}
