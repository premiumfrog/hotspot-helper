package com.hotspothelper.service.block

// Turns hit sources into deltas for the rule table: resolver blocks arrive one at a time,
// iptables counters arrive as running totals that reset when chains are rebuilt.
class RuleHitTracker {
    private val resolverHits = HashMap<Long, Long>()
    private val lastCounters = HashMap<Long, Long>()

    fun onResolverBlock(ruleId: Long) {
        resolverHits[ruleId] = (resolverHits[ruleId] ?: 0) + 1
    }

    // @param counters Map<Long, Long> - current iptables packet totals per rule
    // @return Map<Long, Long> - hits since the last call, resolver and iptables combined
    fun drain(counters: Map<Long, Long>): Map<Long, Long> {
        val deltas = HashMap(resolverHits)
        resolverHits.clear()
        counters.forEach { (id, total) ->
            val previous = lastCounters[id] ?: 0
            // A total below the last one means the chain was flushed and rebuilt, so the total is all new.
            val delta = if (total >= previous) total - previous else total
            if (delta > 0) deltas[id] = (deltas[id] ?: 0) + delta
        }
        lastCounters.clear()
        lastCounters.putAll(counters)
        return deltas
    }
}
