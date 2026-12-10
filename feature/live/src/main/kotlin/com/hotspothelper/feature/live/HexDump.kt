package com.hotspothelper.feature.live

import java.util.Locale

// Classic offset / hex / ASCII dump for the event detail view.
object HexDump {
    private const val WIDTH = 16
    private const val PRINTABLE_FIRST = 0x20
    private const val PRINTABLE_LAST = 0x7e

    // @param bytes ByteArray - raw packet, shown in full
    fun format(bytes: ByteArray): String = buildString {
        for (start in bytes.indices step WIDTH) {
            val end = minOf(start + WIDTH, bytes.size)
            append(String.format(Locale.ROOT, "%04x  ", start))
            for (i in start until start + WIDTH) {
                if (i < end) append(String.format(Locale.ROOT, "%02x ", bytes[i].toInt() and 0xff)) else append("   ")
                if (i == start + WIDTH / 2 - 1) append(' ')
            }
            append(' ')
            for (i in start until end) {
                val b = bytes[i].toInt() and 0xff
                append(if (b in PRINTABLE_FIRST..PRINTABLE_LAST) b.toChar() else '.')
            }
            if (end < bytes.size) append('\n')
        }
    }
}
