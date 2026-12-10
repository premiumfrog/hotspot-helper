package com.hotspothelper.parser.decode

import com.hotspothelper.core.model.net.IpAddress

// Rebuilds fragmented IPv4/IPv6 datagrams so large DNS answers over UDP still parse.
// Memory is bounded by datagram count, datagram size and an age limit.
// @param maxDatagrams Int - pending datagrams kept at once, oldest dropped first
// @param timeoutMicros Long - pieces older than this are discarded
class FragmentReassembler(
    private val maxDatagrams: Int = 64,
    private val timeoutMicros: Long = 30_000_000,
) {
    private data class Key(val version: Int, val source: IpAddress, val destination: IpAddress, val protocol: Int, val id: Long)

    private class Pending(val firstSeenMicros: Long) {
        val buffer = ByteArray(MAX_DATAGRAM)
        val covered = java.util.BitSet(MAX_DATAGRAM)
        var totalLength = -1
    }

    private val pending = LinkedHashMap<Key, Pending>()

    // Adds one piece; returns the whole upper-layer payload once every byte has arrived.
    // @param payload ByteArray - this piece's bytes (already copied out of the record)
    fun add(packet: IpPacket, payload: ByteArray, tsMicros: Long): ByteArray? {
        val fragment = packet.fragment ?: return payload
        expire(tsMicros)
        if (packet.truncated) return null
        val end = fragment.offset + payload.size
        if (end > MAX_DATAGRAM) return null
        val key = Key(packet.version, packet.source, packet.destination, packet.protocol, fragment.id)
        val entry = pending.getOrPut(key) {
            if (pending.size >= maxDatagrams) pending.remove(pending.keys.first())
            Pending(tsMicros)
        }
        // First writer wins on overlap, so a later overlapping piece cannot rewrite data.
        for (i in payload.indices) {
            val at = fragment.offset + i
            if (!entry.covered[at]) {
                entry.buffer[at] = payload[i]
                entry.covered.set(at)
            }
        }
        if (!fragment.moreFragments) entry.totalLength = end
        val total = entry.totalLength
        if (total < 0 || entry.covered.nextClearBit(0) < total) return null
        pending.remove(key)
        return entry.buffer.copyOf(total)
    }

    private fun expire(nowMicros: Long) {
        val iterator = pending.values.iterator()
        while (iterator.hasNext()) {
            if (nowMicros - iterator.next().firstSeenMicros > timeoutMicros) iterator.remove()
        }
    }

    val pendingCount: Int get() = pending.size

    private companion object {
        const val MAX_DATAGRAM = 65_535
    }
}
