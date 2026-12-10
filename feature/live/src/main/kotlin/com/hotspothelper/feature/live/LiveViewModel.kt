package com.hotspothelper.feature.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.port.LiveEventSource
import com.hotspothelper.data.db.FeedFilter
import com.hotspothelper.data.event.EventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// What the Live feed draws from memory; older rows come from the paged flow.
data class LiveUiState(
    val items: List<FeedItem> = emptyList(),
    val filter: LiveFilter = LiveFilter(),
    val paused: Boolean = false,
    val heldCount: Int = 0,
    val clients: List<String> = emptyList(),
)

@HiltViewModel
class LiveViewModel @Inject constructor(
    live: LiveEventSource,
    events: EventRepository,
) : ViewModel() {
    private val window = LiveWindow()
    private val snapshot = MutableStateFlow(Snapshot())
    private val filter = MutableStateFlow(LiveFilter())

    val state: StateFlow<LiveUiState> = combine(snapshot, filter) { snap, f ->
        LiveUiState(snap.items.filter(f::matches), f, snap.paused, snap.held, snap.clients)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LiveUiState())

    // Search is debounced so typing does not rebuild the paged query per keystroke.
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val older: Flow<PagingData<FeedItem>> = filter.debounce(SEARCH_DEBOUNCE_MS).flatMapLatest { f ->
        events.feed(FeedFilter(types = f.types, clientIp = f.clientIp, search = f.search.ifBlank { null }))
    }.cachedIn(viewModelScope)

    init {
        viewModelScope.launch {
            live.events.collect { batch ->
                window.add(batch)
                publish()
            }
        }
    }

    fun toggleType(type: EventType) = filter.update { f -> f.copy(types = if (type in f.types) f.types - type else f.types + type) }

    fun setClient(ip: String?) = filter.update { it.copy(clientIp = ip) }

    fun setSearch(text: String) = filter.update { it.copy(search = text.take(MAX_SEARCH)) }

    fun togglePause() {
        if (window.paused) window.resume() else window.pause()
        publish()
    }

    private fun publish() {
        val items = window.items
        snapshot.value = Snapshot(items, window.paused, window.heldCount, items.map { it.clientIp }.distinct().sorted())
    }

    private data class Snapshot(
        val items: List<FeedItem> = emptyList(),
        val paused: Boolean = false,
        val held: Int = 0,
        val clients: List<String> = emptyList(),
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_SEARCH = 200
    }
}
