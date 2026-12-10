package com.hotspothelper.parser.bytes

// Thrown inside the parser when a packet is shorter than its headers claim.
// Never escapes TrafficAnalyzer.parse; it is counted and the packet is skipped.
class MalformedPacketException(message: String) : RuntimeException(message) {
    // Stack traces are useless for bad input and costly at packet rates.
    override fun fillInStackTrace(): Throwable = this
}

// Bounds-checked big-endian reader over a slice of a byte array.
// All packet decoding goes through this so malformed input fails in one predictable way.
// @param data ByteArray - backing bytes
// @param start Int - first readable index
// @param end Int - exclusive end of the readable slice
class ByteCursor(val data: ByteArray, start: Int = 0, end: Int = data.size) {
    var position: Int = start
        private set
    val limit: Int = end.coerceIn(0, data.size)

    init {
        if (start < 0 || start > limit) throw MalformedPacketException("cursor start $start outside 0..$limit")
    }

    val remaining: Int get() = limit - position

    fun require(count: Int) {
        if (count < 0 || count > remaining) throw MalformedPacketException("need $count bytes, have $remaining")
    }

    fun u8(): Int {
        require(1)
        return data[position++].toInt() and 0xFF
    }

    fun u16(): Int {
        require(2)
        val v = (data[position].toInt() and 0xFF shl 8) or (data[position + 1].toInt() and 0xFF)
        position += 2
        return v
    }

    fun u24(): Int = (u8() shl 16) or u16()

    fun u32(): Long {
        require(4)
        val v = readU32(data, position)
        position += 4
        return v
    }

    fun skip(count: Int) {
        require(count)
        position += count
    }

    fun bytes(count: Int): ByteArray {
        require(count)
        val out = data.copyOfRange(position, position + count)
        position += count
        return out
    }

    // A sub-cursor over the next count bytes; this cursor moves past them.
    fun slice(count: Int): ByteCursor {
        require(count)
        val sub = ByteCursor(data, position, position + count)
        position += count
        return sub
    }

    fun seek(absolute: Int) {
        if (absolute < 0 || absolute > limit) throw MalformedPacketException("seek $absolute outside 0..$limit")
        position = absolute
    }

    companion object {
        fun readU16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF shl 8) or (b[o + 1].toInt() and 0xFF)

        fun readU32(b: ByteArray, o: Int): Long =
            ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
                ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
    }
}
