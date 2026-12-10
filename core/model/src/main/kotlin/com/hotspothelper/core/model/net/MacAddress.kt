package com.hotspothelper.core.model.net

// Formats a 6-byte hardware address as aa:bb:cc:dd:ee:ff.
// Client records key on MAC, and many clients randomise it per network.
object MacAddress {
    // @param bytes ByteArray - frame bytes
    // @param offset Int - first byte of the address
    fun format(bytes: ByteArray, offset: Int): String? {
        if (offset < 0 || offset + 6 > bytes.size) return null
        return (0 until 6).joinToString(":") { i -> "%02x".format(bytes[offset + i].toInt() and 0xFF) }
    }

    // True when the locally administered bit is set, which marks a randomised MAC.
    // @param mac String - formatted address
    fun isLocallyAdministered(mac: String): Boolean =
        mac.substringBefore(':').toIntOrNull(16)?.let { it and 0x02 != 0 } ?: false
}
