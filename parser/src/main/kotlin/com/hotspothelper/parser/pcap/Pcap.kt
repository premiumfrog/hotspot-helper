package com.hotspothelper.parser.pcap

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Link-layer header types (DLT values) the parser understands.
object LinkType {
    const val ETHERNET = 1
    const val RAW = 101
    const val RAW_ALT_12 = 12
    const val RAW_ALT_14 = 14
    const val LINUX_SLL = 113
    const val IPV4 = 228
    const val IPV6 = 229
    const val LINUX_SLL2 = 276
}

// The 24-byte pcap file header.
// @param nanosecond Boolean - timestamps carry nanoseconds instead of microseconds
// @param swapped Boolean - file was written in the opposite byte order to big-endian
data class PcapGlobalHeader(
    val versionMajor: Int,
    val versionMinor: Int,
    val snaplen: Int,
    val linkType: Int,
    val nanosecond: Boolean,
    val swapped: Boolean,
)

// One captured packet.
// @param tsMicros Long - capture time in epoch microseconds
// @param data ByteArray - captured bytes, possibly shorter than originalLength
data class PcapRecord(
    val tsMicros: Long,
    val originalLength: Int,
    val data: ByteArray,
    val linkType: Int,
) {
    val truncated: Boolean get() = data.size < originalLength

    override fun equals(other: Any?): Boolean = other is PcapRecord &&
        tsMicros == other.tsMicros &&
        originalLength == other.originalLength &&
        linkType == other.linkType &&
        data.contentEquals(other.data)

    override fun hashCode(): Int = (tsMicros.hashCode() * 31 + originalLength) * 31 + data.contentHashCode()
}

class PcapFormatException(message: String) : IOException(message)

// Pcap constants and encoders shared by the reader, the rotating writer and test fixtures.
object PcapFormat {
    const val GLOBAL_HEADER_SIZE = 24
    const val RECORD_HEADER_SIZE = 16
    const val MAGIC_MICROS = 0xA1B2C3D4.toInt()
    const val MAGIC_NANOS = 0xA1B23C4D.toInt()

    // Upper bound on one record, so a corrupt length cannot trigger a huge allocation.
    const val MAX_RECORD_BYTES = 262_144 + 1024

    // Encodes a little-endian microsecond pcap header, the format Wireshark reads everywhere.
    // @param snaplen Int - snapshot length tcpdump was started with
    // @param linkType Int - DLT of the records that follow
    fun encodeGlobalHeader(snaplen: Int, linkType: Int): ByteArray =
        ByteBuffer.allocate(GLOBAL_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(MAGIC_MICROS)
            .putShort(2)
            .putShort(4)
            .putInt(0)
            .putInt(0)
            .putInt(snaplen)
            .putInt(linkType)
            .array()

    // Encodes a little-endian record header for the record.
    fun encodeRecordHeader(record: PcapRecord): ByteArray =
        ByteBuffer.allocate(RECORD_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putInt((record.tsMicros / 1_000_000).toInt())
            .putInt((record.tsMicros % 1_000_000).toInt())
            .putInt(record.data.size)
            .putInt(record.originalLength)
            .array()

    // Writes header and data; returns bytes written.
    fun writeRecord(out: OutputStream, record: PcapRecord): Int {
        out.write(encodeRecordHeader(record))
        out.write(record.data)
        return RECORD_HEADER_SIZE + record.data.size
    }

    fun parseGlobalHeader(bytes: ByteArray): PcapGlobalHeader {
        if (bytes.size < GLOBAL_HEADER_SIZE) throw PcapFormatException("pcap header too short")
        val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val magic = be.getInt(0)
        val (order, nanos) = when (magic) {
            MAGIC_MICROS -> ByteOrder.BIG_ENDIAN to false
            MAGIC_NANOS -> ByteOrder.BIG_ENDIAN to true
            Integer.reverseBytes(MAGIC_MICROS) -> ByteOrder.LITTLE_ENDIAN to false
            Integer.reverseBytes(MAGIC_NANOS) -> ByteOrder.LITTLE_ENDIAN to true
            else -> throw PcapFormatException("not a pcap stream (magic %08x)".format(magic))
        }
        val buf = ByteBuffer.wrap(bytes).order(order)
        return PcapGlobalHeader(
            versionMajor = buf.getShort(4).toInt() and 0xFFFF,
            versionMinor = buf.getShort(6).toInt() and 0xFFFF,
            snaplen = buf.getInt(16),
            linkType = buf.getInt(20) and 0x0FFFFFFF,
            nanosecond = nanos,
            swapped = order == ByteOrder.LITTLE_ENDIAN,
        )
    }
}

// Reads a pcap stream (file or tcpdump's `-w -` output) record by record.
// The capture pipeline needs record boundaries to rotate files and feed the parser.
// @param input InputStream - stream positioned at the global header
class PcapStreamReader(input: InputStream) {
    private val stream = DataInputStream(input)
    private val recordHeader = ByteArray(PcapFormat.RECORD_HEADER_SIZE)

    // Null until readHeader() succeeds.
    var header: PcapGlobalHeader? = null
        private set

    fun readHeader(): PcapGlobalHeader {
        val bytes = ByteArray(PcapFormat.GLOBAL_HEADER_SIZE)
        try {
            stream.readFully(bytes)
        } catch (e: EOFException) {
            throw PcapFormatException("stream ended before the pcap header: ${e.message}")
        }
        return PcapFormat.parseGlobalHeader(bytes).also { header = it }
    }

    // Next record, or null at a clean end of stream.
    // Throws PcapFormatException when a record header is corrupt or the stream ends mid-record.
    fun next(): PcapRecord? {
        val h = header ?: readHeader()
        val first = stream.read()
        if (first < 0) return null
        recordHeader[0] = first.toByte()
        try {
            stream.readFully(recordHeader, 1, recordHeader.size - 1)
        } catch (e: EOFException) {
            throw PcapFormatException("stream ended inside a record header: ${e.message}")
        }
        val buf = ByteBuffer.wrap(recordHeader).order(if (h.swapped) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val seconds = buf.getInt(0).toLong() and 0xFFFFFFFFL
        val fraction = buf.getInt(4).toLong() and 0xFFFFFFFFL
        val included = buf.getInt(8)
        val original = buf.getInt(12)
        if (included < 0 || included > PcapFormat.MAX_RECORD_BYTES || original < included) {
            throw PcapFormatException("corrupt record lengths incl=$included orig=$original")
        }
        val data = ByteArray(included)
        try {
            stream.readFully(data)
        } catch (e: EOFException) {
            throw PcapFormatException("stream ended inside a record: ${e.message}")
        }
        val micros = seconds * 1_000_000 + if (h.nanosecond) fraction / 1000 else fraction
        return PcapRecord(micros, original, data, h.linkType)
    }
}
