package com.hotspothelper.blocking.dns

import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule

// Matches query names against domain and suffix rules, optionally scoped to one client.
// Lookups walk the name's labels once, so cost is per label, not per rule.
// @param rules List<ValidatedRule.Domain> - enabled, validated domain rules
class BlocklistMatcher(rules: List<ValidatedRule.Domain>) {
    private val exact: Map<String, List<ValidatedRule.Domain>> = rules.filterNot { it.includeSubdomains }.groupBy { it.name.value }
    private val suffix: Map<String, List<ValidatedRule.Domain>> = rules.filter { it.includeSubdomains }.groupBy { it.name.value }

    val isEmpty: Boolean get() = exact.isEmpty() && suffix.isEmpty()

    // First rule that blocks this name for this client, or null.
    // @param qname String - query name from the wire
    // @param client IpAddress - querying client
    fun match(qname: String, client: IpAddress): ValidatedRule.Domain? {
        if (isEmpty) return null
        val name = qname.trimEnd('.').lowercase()
        if (name.isEmpty()) return null
        exact[name]?.firstOrNull { it.appliesTo(client) }?.let { return it }
        var candidate = name
        while (true) {
            suffix[candidate]?.firstOrNull { it.appliesTo(client) }?.let { return it }
            val dot = candidate.indexOf('.')
            if (dot < 0) return null
            candidate = candidate.substring(dot + 1)
        }
    }

    private fun ValidatedRule.Domain.appliesTo(client: IpAddress) = scope == null || scope == client

    companion object {
        val EMPTY = BlocklistMatcher(emptyList())
    }
}
