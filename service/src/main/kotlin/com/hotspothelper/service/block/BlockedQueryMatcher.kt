package com.hotspothelper.service.block

import com.hotspothelper.core.model.event.DnsEvent
import kotlin.math.abs

// A resolver block waiting to be tied to the DNS event the capture recorded for the same lookup.
data class PendingBlock(val tsMillis: Long, val clientIp: String, val qname: String)

// Ties resolver blocks to captured DNS events, so the feed can show which lookups were blocked.
// The capture sees the client's query before netfilter redirects it, so the two arrive separately and are matched by
// client, name and time. Not thread-safe; used from the session pipeline only.
// @param windowMillis Long - how far apart a block and an event may be
class BlockedQueryMatcher(private val windowMillis: Long = DEFAULT_WINDOW_MS) {
    private val pending = ArrayDeque<PendingBlock>()

    val size: Int get() = pending.size

    fun add(block: PendingBlock) {
        if (pending.size >= MAX_PENDING) pending.removeFirst()
        pending.addLast(block.copy(qname = normalize(block.qname)))
    }

    // Marks events that match a pending block and consumes those blocks.
    // @param events List<DnsEvent> - events about to be stored
    fun mark(events: List<DnsEvent>): List<DnsEvent> = events.map { event ->
        val name = normalize(event.qname)
        val atMillis = event.tsMicros / MICROS_PER_MILLI
        val match = pending.firstOrNull { block ->
            block.clientIp == event.clientIp && block.qname == name && abs(block.tsMillis - atMillis) <= windowMillis
        }
        if (match == null) {
            event
        } else {
            pending.remove(match)
            event.copy(blocked = true)
        }
    }

    // Blocks older than the window that no batch matched; the caller tries them against stored events once.
    fun expire(nowMillis: Long): List<PendingBlock> {
        val expired = pending.filter { nowMillis - it.tsMillis > windowMillis }
        pending.removeAll(expired.toSet())
        return expired
    }

    private companion object {
        const val DEFAULT_WINDOW_MS = 5_000L
        const val MAX_PENDING = 2_000
        const val MICROS_PER_MILLI = 1_000L

        fun normalize(name: String) = name.trimEnd('.').lowercase()
    }
}
