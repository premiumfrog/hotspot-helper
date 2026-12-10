package com.hotspothelper.parser.decode

import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.MacAddress
import com.hotspothelper.parser.bytes.ByteCursor
import com.hotspothelper.parser.bytes.MalformedPacketException
import com.hotspothelper.parser.pcap.LinkType

// Result of link-layer decoding: where the IP header starts and the source MAC, when known.
data class LinkFrame(val sourceMac: String?, val etherType: Int, val payloadOffset: Int)

// An IP packet with its upper-layer payload located inside the record bytes.
// @param payloadLength Int - bytes the IP header says the payload has, may exceed what was captured
// @param capturedPayload Int - payload bytes actually present in the record
// @param fragment Fragment? - set when this is one piece of a fragmented datagram
data class IpPacket(
    val version: Int,
    val source: IpAddress,
    val destination: IpAddress,
    val protocol: Int,
    val payloadOffset: Int,
    val payloadLength: Int,
    val capturedPayload: Int,
    val fragment: Fragment?,
) {
    val truncated: Boolean get() = capturedPayload < payloadLength

    // @param offset Int - byte offset of this piece in the original datagram payload
    data class Fragment(val id: Long, val offset: Int, val moreFragments: Boolean)
}

data class TcpSegment(
    val sourcePort: Int,
    val destinationPort: Int,
    val sequence: Long,
    val flags: Int,
    val payloadOffset: Int,
    val payloadLength: Int,
    val capturedPayload: Int,
) {
    val syn: Boolean get() = flags and SYN != 0
    val fin: Boolean get() = flags and FIN != 0
    val rst: Boolean get() = flags and RST != 0
    val ack: Boolean get() = flags and ACK != 0

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val ACK = 0x10
    }
}

data class UdpDatagram(val sourcePort: Int, val destinationPort: Int, val payloadOffset: Int, val payloadLength: Int)

// Stateless decoders for link, network and transport headers.
// Each throws MalformedPacketException on bad input; callers decide whether to skip.
object PacketDecoder {
    const val ETHERTYPE_IPV4 = 0x0800
    const val ETHERTYPE_IPV6 = 0x86DD
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    private const val ETHERTYPE_VLAN = 0x8100
    private const val ETHERTYPE_QINQ = 0x88A8
    private const val MAX_VLAN_TAGS = 2
    private const val MAX_IPV6_EXTENSIONS = 8

    // @param data ByteArray - record bytes
    // @param linkType Int - DLT from the pcap header
    fun decodeLink(data: ByteArray, linkType: Int): LinkFrame = when (linkType) {
        LinkType.ETHERNET -> decodeEthernet(data)
        LinkType.LINUX_SLL -> {
            val c = ByteCursor(data)
            c.skip(4)
            val addrLen = c.u16()
            val addrStart = c.position
            c.skip(8)
            val proto = c.u16()
            LinkFrame(if (addrLen == 6) MacAddress.format(data, addrStart) else null, proto, c.position)
        }
        LinkType.LINUX_SLL2 -> {
            val c = ByteCursor(data)
            val proto = c.u16()
            c.skip(8)
            val addrLen = c.u8()
            val addrStart = c.position
            c.skip(8)
            LinkFrame(if (addrLen == 6) MacAddress.format(data, addrStart) else null, proto, c.position)
        }
        LinkType.RAW, LinkType.RAW_ALT_12, LinkType.RAW_ALT_14, LinkType.IPV4, LinkType.IPV6 -> {
            if (data.isEmpty()) throw MalformedPacketException("empty raw packet")
            val version = data[0].toInt() ushr 4
            LinkFrame(null, if (version == 6) ETHERTYPE_IPV6 else ETHERTYPE_IPV4, 0)
        }
        else -> throw MalformedPacketException("unsupported link type $linkType")
    }

    private fun decodeEthernet(data: ByteArray): LinkFrame {
        val c = ByteCursor(data)
        c.skip(6)
        val srcStart = c.position
        c.skip(6)
        var type = c.u16()
        var tags = 0
        while ((type == ETHERTYPE_VLAN || type == ETHERTYPE_QINQ) && tags < MAX_VLAN_TAGS) {
            c.skip(2)
            type = c.u16()
            tags++
        }
        return LinkFrame(MacAddress.format(data, srcStart), type, c.position)
    }

    // Decodes an IPv4 or IPv6 header starting at offset.
    // @param originalLength Int - on-the-wire length of the record, to tell truncation from short packets
    fun decodeIp(data: ByteArray, offset: Int): IpPacket {
        if (offset >= data.size) throw MalformedPacketException("no IP header")
        return when (data[offset].toInt() ushr 4) {
            4 -> decodeIpv4(data, offset)
            6 -> decodeIpv6(data, offset)
            else -> throw MalformedPacketException("not IPv4 or IPv6")
        }
    }

    private fun decodeIpv4(data: ByteArray, offset: Int): IpPacket {
        val c = ByteCursor(data, offset)
        val vihl = c.u8()
        val headerLength = (vihl and 0x0F) * 4
        if (headerLength < 20) throw MalformedPacketException("IPv4 IHL too small")
        c.skip(1)
        val totalLength = c.u16()
        val id = c.u16().toLong()
        val flagsFrag = c.u16()
        c.skip(1)
        val protocol = c.u8()
        c.skip(2)
        val src = IpAddress.fromBytes(c.bytes(4), 0, 4) ?: throw MalformedPacketException("bad src")
        val dst = IpAddress.fromBytes(c.bytes(4), 0, 4) ?: throw MalformedPacketException("bad dst")
        if (totalLength < headerLength) throw MalformedPacketException("IPv4 total length < header")
        val payloadOffset = offset + headerLength
        if (payloadOffset > data.size) throw MalformedPacketException("IPv4 options truncated")
        val payloadLength = totalLength - headerLength
        val captured = minOf(payloadLength, data.size - payloadOffset)
        val more = flagsFrag and 0x2000 != 0
        val fragOffset = (flagsFrag and 0x1FFF) * 8
        val fragment = if (more || fragOffset > 0) IpPacket.Fragment(id, fragOffset, more) else null
        return IpPacket(4, src, dst, protocol, payloadOffset, payloadLength, captured, fragment)
    }

    private fun decodeIpv6(data: ByteArray, offset: Int): IpPacket {
        val c = ByteCursor(data, offset)
        c.skip(4)
        val payloadLength = c.u16()
        var next = c.u8()
        c.skip(1)
        val src = IpAddress.fromBytes(c.bytes(16), 0, 16) ?: throw MalformedPacketException("bad src")
        val dst = IpAddress.fromBytes(c.bytes(16), 0, 16) ?: throw MalformedPacketException("bad dst")
        val end = offset + 40 + payloadLength
        var fragment: IpPacket.Fragment? = null
        var hops = 0
        while (hops++ < MAX_IPV6_EXTENSIONS) {
            when (next) {
                0, 43, 60 -> {
                    val nh = c.u8()
                    val len = (c.u8() + 1) * 8
                    c.skip(len - 2)
                    next = nh
                }
                44 -> {
                    val nh = c.u8()
                    c.skip(1)
                    val offFlags = c.u16()
                    val id = c.u32()
                    fragment = IpPacket.Fragment(id, (offFlags ushr 3) * 8, offFlags and 1 != 0)
                    next = nh
                }
                51 -> {
                    val nh = c.u8()
                    val len = (c.u8() + 2) * 4
                    c.skip(len - 2)
                    next = nh
                }
                else -> break
            }
        }
        val payloadOffset = c.position
        val upperLength = end - payloadOffset
        if (upperLength < 0) throw MalformedPacketException("IPv6 extension headers exceed payload")
        val captured = minOf(upperLength, data.size - payloadOffset)
        return IpPacket(6, src, dst, next, payloadOffset, upperLength, captured, fragment)
    }

    // Decodes a TCP header inside an IP payload.
    // @param available Int - captured bytes from offset
    // @param declared Int - payload length from the IP header
    fun decodeTcp(data: ByteArray, offset: Int, available: Int, declared: Int): TcpSegment {
        val c = ByteCursor(data, offset, offset + available)
        val sp = c.u16()
        val dp = c.u16()
        val seq = c.u32()
        c.skip(4)
        val offsetFlags = c.u16()
        val headerLength = (offsetFlags ushr 12) * 4
        if (headerLength < 20 || headerLength > declared) throw MalformedPacketException("bad TCP data offset")
        if (headerLength > available) throw MalformedPacketException("TCP header truncated")
        return TcpSegment(
            sourcePort = sp,
            destinationPort = dp,
            sequence = seq,
            flags = offsetFlags and 0x3F,
            payloadOffset = offset + headerLength,
            payloadLength = declared - headerLength,
            capturedPayload = available - headerLength,
        )
    }

    // Decodes a UDP header; the payload is clamped to what the IP layer declared.
    fun decodeUdp(data: ByteArray, offset: Int, available: Int, declared: Int): UdpDatagram {
        val c = ByteCursor(data, offset, offset + available)
        val sp = c.u16()
        val dp = c.u16()
        val length = c.u16()
        if (length < 8) throw MalformedPacketException("UDP length < 8")
        val payloadLength = minOf(length, declared) - 8
        return UdpDatagram(sp, dp, offset + 8, payloadLength.coerceAtLeast(0))
    }
}
