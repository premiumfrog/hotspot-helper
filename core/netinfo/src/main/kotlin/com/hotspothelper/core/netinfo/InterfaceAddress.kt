package com.hotspothelper.core.netinfo

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr

// One address assigned to one interface.
// @param iface InterfaceName - owning interface
// @param address IpAddress - assigned address
// @param prefixLength Int - on-link prefix length
// @param linkScope Boolean - true for link-local scope addresses
data class InterfaceAddress(
    val iface: InterfaceName,
    val address: IpAddress,
    val prefixLength: Int,
    val linkScope: Boolean = false,
) {
    val network: IpCidr get() = IpCidr.of(address, prefixLength)
}

// Parses `ip -o -4 addr show` and `ip -o -6 addr show` output.
// The output is untrusted text; unparseable lines are skipped, never thrown on.
object IpAddrParser {
    private val WHITESPACE = Regex("\\s+")

    // @param lines List<String> - one-line-per-address output of `ip -o addr show`
    fun parse(lines: List<String>): List<InterfaceAddress> = lines.mapNotNull(::parseLine)

    // Example: `23: wlan1    inet 192.168.43.1/24 brd 192.168.43.255 scope global wlan1\       valid_lft forever`
    private fun parseLine(line: String): InterfaceAddress? {
        val tokens = line.substringBefore('\\').trim().split(WHITESPACE)
        if (tokens.size < 4 || !tokens[0].endsWith(":")) return null
        val iface = InterfaceName.parse(tokens[1].substringBefore('@')) ?: return null
        val familyIndex = tokens.indexOfFirst { it == "inet" || it == "inet6" }
        if (familyIndex < 0 || familyIndex + 1 >= tokens.size) return null
        val cidrText = tokens[familyIndex + 1]
        val slash = cidrText.indexOf('/')
        if (slash <= 0) return null
        val address = IpAddress.parse(cidrText.substring(0, slash)) ?: return null
        val prefix = cidrText.substring(slash + 1).toIntOrNull() ?: return null
        if (prefix !in 0..address.bitLength) return null
        if ((tokens[familyIndex] == "inet") != (address is IpAddress.V4)) return null
        val scopeIndex = tokens.indexOf("scope")
        val linkScope = scopeIndex >= 0 && tokens.getOrNull(scopeIndex + 1) == "link"
        return InterfaceAddress(iface, address, prefix, linkScope)
    }
}
