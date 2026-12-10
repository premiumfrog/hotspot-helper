package com.hotspothelper.parser.tcp

import java.util.TreeMap

// What the reassembler hands to a protocol parser.
sealed interface StreamChunk {
    class Data(val bytes: ByteArray) : StreamChunk

    // Bytes are missing (loss, capture start mid-flow, or snaplen truncation); parsers must resync.
    data object Gap : StreamChunk
}

// In-order byte stream for one direction of a TCP connection.
// HTTP messages and TLS ClientHellos often span segments and arrive out of order.
// @param maxBufferedBytes Int - out-of-order bytes kept before declaring a gap
class TcpStream(private val maxBufferedBytes: Int = 256 * 1024) {
    private var nextSequence: Long = -1
    private val outOfOrder = TreeMap<Long, ByteArray>(::compareSequence)
    private var bufferedBytes = 0

    // Feeds one segment and returns the bytes that are now contiguous.
    // @param sequence Long - TCP sequence number of the first payload byte (or of SYN)
    // @param payload ByteArray - captured payload bytes
    // @param declaredLength Int - payload length per the IP header; larger than payload when truncated
    @Suppress("ReturnCount")
    fun onSegment(sequence: Long, payload: ByteArray, declaredLength: Int, syn: Boolean): List<StreamChunk> {
        if (syn) {
            nextSequence = (sequence + 1) and SEQ_MASK
            return if (payload.isEmpty()) emptyList() else onSegment(nextSequence, payload, declaredLength, false)
        }
        if (declaredLength == 0) return emptyList()
        if (nextSequence < 0) nextSequence = sequence
        val out = ArrayList<StreamChunk>(2)
        val truncated = payload.size < declaredLength
        val delta = compareSequence(sequence, nextSequence)
        when {
            delta > 0 -> {
                if (!truncated) buffer(sequence, payload, out)
            }
            else -> deliver(sequence, payload, declaredLength, truncated, out)
        }
        drain(out)
        return out
    }

    private fun deliver(sequence: Long, payload: ByteArray, declaredLength: Int, truncated: Boolean, out: MutableList<StreamChunk>) {
        val skip = compareSequence(nextSequence, sequence)
        if (skip >= declaredLength) return
        if (skip < payload.size) out += StreamChunk.Data(payload.copyOfRange(skip, payload.size))
        if (truncated) out += StreamChunk.Gap
        nextSequence = (sequence + declaredLength) and SEQ_MASK
    }

    private fun buffer(sequence: Long, payload: ByteArray, out: MutableList<StreamChunk>) {
        if (outOfOrder.containsKey(sequence)) return
        outOfOrder[sequence] = payload
        bufferedBytes += payload.size
        if (bufferedBytes > maxBufferedBytes) {
            // Too much is missing: skip ahead to the earliest buffered segment.
            out += StreamChunk.Gap
            nextSequence = outOfOrder.firstKey()
        }
    }

    private fun drain(out: MutableList<StreamChunk>) {
        while (outOfOrder.isNotEmpty()) {
            val first = outOfOrder.firstKey()
            if (compareSequence(first, nextSequence) > 0) return
            val bytes = outOfOrder.remove(first)!!
            bufferedBytes -= bytes.size
            deliver(first, bytes, bytes.size, false, out)
        }
    }

    companion object {
        private const val SEQ_MASK = 0xFFFFFFFFL

        // Signed distance a - b in 32-bit sequence space.
        fun compareSequence(a: Long, b: Long): Int = (a - b).toInt()
    }
}
