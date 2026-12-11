package com.hotspothelper.data.export

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Joins a session's rotated capture files into one classic pcap that Wireshark opens directly.
// Keeps the first file's global header and copies only whole records, so a file cut off by a crash
// can't shift the records after it.
object PcapMerger {
    private const val GLOBAL_HEADER = 24
    private const val RECORD_HEADER = 16
    private const val INCLUDED_LENGTH_AT = 8
    private const val MAX_RECORD = 262_144 + 1_024
    private val MAGICS = setOf(0xa1b2c3d4.toInt(), 0xa1b23c4d.toInt())

    // @param files List<File> - capture files in capture order
    // @param out OutputStream - destination; not closed here
    // @return Long - records written
    fun write(files: List<File>, out: OutputStream): Long {
        if (files.isEmpty()) throw IOException("This session has no capture files")
        var header: ByteArray? = null
        var records = 0L
        files.forEach { file ->
            DataInputStream(file.inputStream().buffered()).use { input ->
                val fileHeader = ByteArray(GLOBAL_HEADER)
                try {
                    input.readFully(fileHeader)
                } catch (_: EOFException) {
                    return@use // empty or cut-off file: nothing to copy
                }
                val order = byteOrder(fileHeader) ?: throw IOException("${file.name} is not a pcap file")
                val first = header
                if (first == null) {
                    header = fileHeader
                    out.write(fileHeader)
                } else if (!first.contentEquals(fileHeader)) {
                    throw IOException("${file.name} was captured with different settings")
                }
                records += copyRecords(input, out, order)
            }
        }
        if (header == null) throw IOException("This session's capture files are empty")
        return records
    }

    private fun byteOrder(header: ByteArray): ByteOrder? = listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)
        .firstOrNull { ByteBuffer.wrap(header).order(it).getInt(0) in MAGICS }

    // Copies records until the end of the file or the first incomplete one.
    private fun copyRecords(input: DataInputStream, out: OutputStream, order: ByteOrder): Long {
        val recordHeader = ByteArray(RECORD_HEADER)
        val body = ByteArray(MAX_RECORD)
        var count = 0L
        while (true) {
            try {
                input.readFully(recordHeader)
                val included = ByteBuffer.wrap(recordHeader).order(order).getInt(INCLUDED_LENGTH_AT)
                if (included !in 0..MAX_RECORD) return count
                input.readFully(body, 0, included)
                out.write(recordHeader)
                out.write(body, 0, included)
                count++
            } catch (_: EOFException) {
                return count
            }
        }
    }
}
