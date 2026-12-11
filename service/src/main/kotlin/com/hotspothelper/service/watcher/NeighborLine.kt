package com.hotspothelper.service.watcher

import com.hotspothelper.core.model.net.IpAddress

// Parses one line of `ip monitor neigh`, e.g. "192.168.43.12 dev wlan2 lladdr aa:bb:cc:dd:ee:ff REACHABLE".
// Root output is still untrusted text, so the MAC and IP are validated before use.
object NeighborLine {
    private val MAC = Regex("[0-9a-f]{2}(:[0-9a-f]{2}){5}")
    private val GONE = setOf("FAILED", "INCOMPLETE")
    private const val BROADCAST = "ff:ff:ff:ff:ff:ff"

    // @param line String - one output line
    // @return MAC to IP, or null for deletions, failed lookups and anything unparsable
    fun parse(line: String): Pair<String, String>? {
        val words = line.trim().split(Regex("\\s+"))
        if (words.firstOrNull() == "Deleted" || words.any { it in GONE }) return null
        val at = words.indexOf("lladdr")
        if (at < 0) return null
        val mac = words.getOrNull(at + 1)?.lowercase() ?: return null
        if (!MAC.matches(mac) || mac == BROADCAST || mac == "00:00:00:00:00:00") return null
        val ip = IpAddress.parse(words.first())?.toCanonicalString() ?: return null
        return mac to ip
    }
}
