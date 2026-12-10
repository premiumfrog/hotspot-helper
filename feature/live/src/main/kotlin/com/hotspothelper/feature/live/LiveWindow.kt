package com.hotspothelper.feature.live

import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem

// Filter chips, client picker and search box.
data class LiveFilter(val types: Set<EventType> = emptySet(), val clientIp: String? = null, val search: String = "") {
    fun matches(item: FeedItem): Boolean {
        if (types.isNotEmpty() && item.type !in types) return false
        if (clientIp != null && item.clientIp != clientIp) return false
        val query = search.trim()
        return query.isEmpty() || item.title.contains(query, ignoreCase = true) || item.subtitle.contains(query, ignoreCase = true)
    }
}

// The in-memory part of the feed: newest first, capped, with a separate buffer while paused.
// Pure so the cap and pause behaviour are unit tested.
// @param capacity Int - items kept; older ones are still reachable through the paged history
class LiveWindow(private val capacity: Int = DEFAULT_CAPACITY) {
    private var shown: List<FeedItem> = emptyList()
    private val held = ArrayDeque<FeedItem>()

    var paused: Boolean = false
        private set

    val items: List<FeedItem> get() = shown
    val heldCount: Int get() = held.size

    // @param batch List<FeedItem> - oldest first, as the service emits them
    fun add(batch: List<FeedItem>) {
        if (batch.isEmpty()) return
        if (paused) {
            batch.forEach { held.addFirst(it) }
            while (held.size > capacity) held.removeLast()
        } else {
            shown = (batch.asReversed() + shown).take(capacity)
        }
    }

    fun pause() {
        paused = true
    }

    fun resume() {
        paused = false
        shown = (held.toList() + shown).take(capacity)
        held.clear()
    }

    fun clear() {
        shown = emptyList()
        held.clear()
    }

    companion object {
        const val DEFAULT_CAPACITY = 5_000
    }
}
