package com.hotspothelper.data.rule

import com.hotspothelper.core.model.net.DomainName

// Result of reading a hosts-format blocklist.
// @param domains List<DomainName> - unique names to block
// @param invalidLines Int - lines that were neither comments nor valid entries
// @param truncated Boolean - the file had more entries than the import limit
data class HostsImport(val domains: List<DomainName>, val invalidLines: Int, val truncated: Boolean)

// Parses hosts files ("0.0.0.0 ads.example.com") and plain one-name-per-line lists.
// The file is untrusted input, so every name is validated and the result is capped.
object HostsFileParser {
    const val MAX_ENTRIES = 200_000
    private const val MAX_LINE = 1_024
    private val SINK_ADDRESSES = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "0", "::0")
    private val LOCAL_NAMES = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost", "ip6-loopback")

    // @param lines Sequence<String> - file lines, read lazily
    fun parse(lines: Sequence<String>): HostsImport {
        val names = LinkedHashSet<DomainName>()
        var invalid = 0
        for (raw in lines) {
            val line = raw.take(MAX_LINE).substringBefore('#').trim()
            if (line.isNotEmpty()) {
                val hosts = hostTokens(line.split(' ', '\t').filter { it.isNotEmpty() })
                if (hosts.isEmpty()) invalid++
                invalid += addNames(hosts, names)
            }
            if (names.size >= MAX_ENTRIES) {
                return HostsImport(names.toList(), invalid, truncated = true)
            }
        }
        return HostsImport(names.toList(), invalid, truncated = false)
    }

    // "<sink> name..." yields the names, a single token is a bare name, anything else is invalid.
    private fun hostTokens(tokens: List<String>): List<String> = when {
        tokens.size == 1 -> tokens
        tokens.size > 1 && tokens[0] in SINK_ADDRESSES -> tokens.drop(1)
        else -> emptyList()
    }

    // Adds valid names up to the cap and returns how many tokens were invalid.
    private fun addNames(tokens: List<String>, into: MutableSet<DomainName>): Int {
        var invalid = 0
        for (token in tokens) {
            if (into.size >= MAX_ENTRIES) break
            if (token.lowercase() !in LOCAL_NAMES) {
                val name = DomainName.parse(token)
                if (name == null) invalid++ else into += name
            }
        }
        return invalid
    }
}
