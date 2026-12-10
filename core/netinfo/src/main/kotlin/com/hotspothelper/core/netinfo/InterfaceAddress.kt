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
    // "<index>: <name>[@peer] inet|inet6 <address>/<prefix> ... [scope <scope>]"
    private val LINE = Regex("""^\s*\d+:\s+([^\s@]+)(?:@\S+)?\s+(inet6?)\s+([0-9A-Fa-f:.]+)/(\d{1,3})(?:\s.*)?$""")
    private val LINK_SCOPE = Regex("""\sscope\s+link(\s|$)""")

    // @param lines List<String> - one-line-per-address output of `ip -o addr show`
    fun parse(lines: List<String>): List<InterfaceAddress> = lines.mapNotNull(::parseLine)

    // Example: `23: wlan1    inet 192.168.43.1/24 brd 192.168.43.255 scope global wlan1\       valid_lft forever`
    private fun parseLine(line: String): InterfaceAddress? {
        val text = line.substringBefore('\\')
        val match = LINE.matchEntire(text) ?: return null
        val groups = match.groupValues
        val iface = InterfaceName.parse(groups[1]) ?: return null
        val address = IpAddress.parse(groups[3]) ?: return null
        val prefix = groups[4].toInt()
        val consistent = (groups[2] == "inet") == (address is IpAddress.V4) && prefix <= address.bitLength
        return if (consistent) InterfaceAddress(iface, address, prefix, LINK_SCOPE.containsMatchIn(text)) else null
    }
}
