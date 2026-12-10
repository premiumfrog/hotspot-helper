package com.hotspothelper.core.model.net

// An address block such as 192.168.43.0/24 or 2001:db8::/32, normalised to its network address.
// Block rules and subnet checks need range math that cannot be fooled by host bits.
data class IpCidr(val network: IpAddress, val prefixLength: Int) {
    init {
        require(prefixLength in 0..network.bitLength) { "Prefix $prefixLength out of range" }
    }

    val isIpv4: Boolean get() = network is IpAddress.V4

    // True when the address falls inside this block and is the same family.
    // @param address IpAddress - address to test
    operator fun contains(address: IpAddress): Boolean = when {
        network is IpAddress.V4 && address is IpAddress.V4 -> {
            val mask = v4Mask(prefixLength)
            (address.value and mask) == (network.value and mask)
        }
        network is IpAddress.V6 && address is IpAddress.V6 -> {
            val (maskHigh, maskLow) = v6Mask(prefixLength)
            (address.high and maskHigh) == (network.high and maskHigh) && (address.low and maskLow) == (network.low and maskLow)
        }
        else -> false
    }

    override fun toString(): String = "${network.toCanonicalString()}/$prefixLength"

    companion object {
        // Parses "addr/prefix" or a bare address (treated as a single host).
        // Host bits are cleared so 192.168.1.7/24 becomes 192.168.1.0/24.
        // @param raw String - CIDR text
        fun parse(raw: String?): IpCidr? {
            val text = raw?.trim() ?: return null
            val slash = text.indexOf('/')
            val address = IpAddress.parse(if (slash >= 0) text.substring(0, slash) else text) ?: return null
            val prefix = if (slash >= 0) {
                val p = text.substring(slash + 1)
                if (p.isEmpty() || p.length > 3 || !p.all(Char::isDigit)) return null
                p.toInt()
            } else {
                address.bitLength
            }
            if (prefix > address.bitLength) return null
            return of(address, prefix)
        }

        // Builds a block from any address inside it.
        // @param address IpAddress - any address in the block
        // @param prefixLength Int - prefix length in bits
        fun of(address: IpAddress, prefixLength: Int): IpCidr = when (address) {
            is IpAddress.V4 -> IpCidr(IpAddress.V4(address.value and v4Mask(prefixLength)), prefixLength)
            is IpAddress.V6 -> {
                val (mh, ml) = v6Mask(prefixLength)
                IpCidr(IpAddress.V6(address.high and mh, address.low and ml), prefixLength)
            }
        }

        private fun v4Mask(prefix: Int): Int = if (prefix == 0) 0 else -1 shl (32 - prefix)

        private fun v6Mask(prefix: Int): Pair<Long, Long> = when {
            prefix == 0 -> 0L to 0L
            prefix <= 64 -> (-1L shl (64 - prefix)) to 0L
            prefix == 128 -> -1L to -1L
            else -> -1L to (-1L shl (128 - prefix))
        }
    }
}
