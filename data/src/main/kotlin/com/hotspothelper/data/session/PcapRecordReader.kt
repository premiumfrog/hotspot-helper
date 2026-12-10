package com.hotspothelper.data.session

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Reads one record's bytes from a capture file at a stored offset, for the event detail hex view.
// The files are written little-endian by the capture writer; lengths are bounded before allocation.
object PcapRecordReader {
    private const val GLOBAL_HEADER = 24
    private const val RECORD_HEADER = 16
    private const val MAX_RECORD = 262_144 + 1_024

    // @param file File - capture file
    // @param offset Long - record header offset
    fun readAt(file: File, offset: Long): ByteArray? = try {
        RandomAccessFile(file, "r").use { raf ->
            if (offset < GLOBAL_HEADER || offset + RECORD_HEADER > raf.length()) return null
            raf.seek(offset)
            val header = ByteArray(RECORD_HEADER).also(raf::readFully)
            val included = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
            if (included !in 0..MAX_RECORD || offset + RECORD_HEADER + included > raf.length()) return null
            ByteArray(included).also(raf::readFully)
        }
    } catch (_: IOException) {
        null
    }
}
