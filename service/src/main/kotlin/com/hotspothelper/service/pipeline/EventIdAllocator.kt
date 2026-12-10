package com.hotspothelper.service.pipeline

import java.util.concurrent.atomic.AtomicLong

// Event ids unique across sessions without a database round trip: session id in the high 32 bits, a counter below.
// @param sessionId Long - Room id of the session, must fit in 31 bits
class EventIdAllocator(sessionId: Long) {
    private val base: Long
    private val next = AtomicLong(1)

    init {
        require(sessionId in 1..Int.MAX_VALUE) { "session id out of range" }
        base = sessionId shl SHIFT
    }

    fun next(): Long {
        val seq = next.getAndIncrement()
        check(seq <= MAX_SEQ) { "event id space exhausted" }
        return base or seq
    }

    private companion object {
        const val SHIFT = 32
        const val MAX_SEQ = 0xFFFF_FFFFL
    }
}
