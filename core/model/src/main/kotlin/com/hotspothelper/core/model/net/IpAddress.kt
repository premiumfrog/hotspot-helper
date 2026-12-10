package com.hotspothelper.core.model.net

// An IPv4 or IPv6 address parsed without any name resolution.
// java.net.InetAddress.getByName may perform DNS, so all parsing here is literal-only.
sealed interface IpAddress {
    val bytes: ByteArray
    val bitLength: Int

    // Canonical text form (dotted quad, or RFC 5952 compressed IPv6).
    fun toCanonicalString(): String

    data class V4(val value: Int) : IpAddress {
        override val bytes: ByteArray
            get() = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
        override val bitLength: Int get() = 32

        override fun toCanonicalString(): String =
            "${value ushr 24 and 0xFF}.${value ushr 16 and 0xFF}.${value ushr 8 and 0xFF}.${value and 0xFF}"

        override fun toString(): String = toCanonicalString()

        // True for RFC 1918, CGNAT and link-local ranges that hotspots hand out.
        fun isPrivate(): Boolean {
            val a = value ushr 24 and 0xFF
            val b = value ushr 16 and 0xFF
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127) ||
                (a == 169 && b == 254)
        }
    }

    data class V6(val high: Long, val low: Long) : IpAddress {
        override val bytes: ByteArray
            get() = ByteArray(16) { i -> ((if (i < 8) high else low) ushr (56 - 8 * (i % 8))).toByte() }
        override val bitLength: Int get() = 128

        override fun toCanonicalString(): String = formatIpv6(this)

        override fun toString(): String = toCanonicalString()

        fun isLinkLocal(): Boolean = (high ushr 54) == 0x3FAL
    }

    companion object {
        // Parses an IPv4 or IPv6 literal; returns null for anything else, including hostnames.
        // @param raw String - address text, IPv6 may carry a %scope suffix which is dropped
        fun parse(raw: String?): IpAddress? {
            val text = raw?.trim() ?: return null
            if (text.isEmpty() || text.length > 45) return null
            return if (':' in text) parseV6(text.substringBefore('%')) else parseV4(text)
        }

        // Builds an address from 4 or 16 raw bytes, as found in packets.
        // @param bytes ByteArray - network-order address bytes
        // @param offset Int - start index in bytes
        // @param length Int - 4 or 16
        fun fromBytes(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): IpAddress? = when (length) {
            4 -> if (offset + 4 <= bytes.size) V4(readInt(bytes, offset)) else null
            16 -> if (offset + 16 <= bytes.size) V6(readLong(bytes, offset), readLong(bytes, offset + 8)) else null
            else -> null
        }

        fun parseV4(text: String): V4? {
            val parts = text.split('.')
            if (parts.size != 4) return null
            var value = 0
            for (part in parts) {
                if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
                if (part.length > 1 && part[0] == '0') return null
                val octet = part.toInt()
                if (octet > 255) return null
                value = (value shl 8) or octet
            }
            return V4(value)
        }

        @Suppress("CyclomaticComplexMethod", "ReturnCount")
        fun parseV6(text: String): V6? {
            if (text.count { it == ':' } < 2) return null
            val doubleColon = text.indexOf("::")
            if (doubleColon >= 0 && text.indexOf("::", doubleColon + 1) >= 0) return null
            val head = if (doubleColon >= 0) text.substring(0, doubleColon) else text
            val tail = if (doubleColon >= 0) text.substring(doubleColon + 2) else ""
            val headGroups = parseGroups(head) ?: return null
            val tailGroups = parseGroups(tail) ?: return null
            val groups = if (doubleColon >= 0) {
                val missing = 8 - headGroups.size - tailGroups.size
                if (missing < 1) return null
                headGroups + List(missing) { 0 } + tailGroups
            } else {
                headGroups
            }
            if (groups.size != 8) return null
            var high = 0L
            var low = 0L
            for (i in 0 until 4) high = (high shl 16) or groups[i].toLong()
            for (i in 4 until 8) low = (low shl 16) or groups[i].toLong()
            return V6(high, low)
        }

        // Splits colon groups; an embedded trailing IPv4 becomes two groups.
        private fun parseGroups(part: String): List<Int>? {
            if (part.isEmpty()) return emptyList()
            val tokens = part.split(':')
            val out = ArrayList<Int>(8)
            tokens.forEachIndexed { index, token ->
                if (index == tokens.lastIndex && '.' in token) {
                    val v4 = parseV4(token) ?: return null
                    out += v4.value ushr 16 and 0xFFFF
                    out += v4.value and 0xFFFF
                } else {
                    if (token.isEmpty() || token.length > 4) return null
                    out += token.toIntOrNull(16) ?: return null
                }
            }
            return out
        }

        private fun readInt(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF shl 24) or (b[o + 1].toInt() and 0xFF shl 16) or
                (b[o + 2].toInt() and 0xFF shl 8) or (b[o + 3].toInt() and 0xFF)

        private fun readLong(b: ByteArray, o: Int): Long =
            (readInt(b, o).toLong() shl 32) or (readInt(b, o + 4).toLong() and 0xFFFFFFFFL)

        private fun formatIpv6(address: V6): String {
            val groups = IntArray(8) { i ->
                val word = if (i < 4) address.high else address.low
                (word ushr (48 - 16 * (i % 4))).toInt() and 0xFFFF
            }
            // Longest run of zero groups (length >= 2) is compressed, first one wins on ties.
            var bestStart = -1
            var bestLen = 0
            var i = 0
            while (i < 8) {
                if (groups[i] == 0) {
                    val start = i
                    while (i < 8 && groups[i] == 0) i++
                    if (i - start > bestLen) {
                        bestStart = start
                        bestLen = i - start
                    }
                } else {
                    i++
                }
            }
            if (bestLen < 2) return groups.joinToString(":") { it.toString(16) }
            val left = groups.take(bestStart).joinToString(":") { it.toString(16) }
            val right = groups.drop(bestStart + bestLen).joinToString(":") { it.toString(16) }
            return "$left::$right"
        }
    }
}
