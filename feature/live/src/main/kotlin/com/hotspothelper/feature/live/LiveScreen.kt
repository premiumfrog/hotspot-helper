package com.hotspothelper.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem

object LiveTags {
    const val LIST = "live_list"
    const val SEARCH = "live_search"
    const val PAUSE = "live_pause"
    const val HELD = "live_held"
    const val EMPTY = "live_empty"

    fun chip(type: EventType) = "live_chip_${type.name}"
}

data class LiveActions(
    val onToggleType: (EventType) -> Unit = {},
    val onClient: (String?) -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onTogglePause: () -> Unit = {},
    val onOpen: (FeedItem) -> Unit = {},
)

@Composable
fun LiveRoute(onOpenEvent: (EventType, Long) -> Unit, viewModel: LiveViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val older = viewModel.older.collectAsLazyPagingItems()
    LiveScreen(
        state = state,
        older = older,
        actions = LiveActions(
            onToggleType = viewModel::toggleType,
            onClient = viewModel::setClient,
            onSearch = viewModel::setSearch,
            onTogglePause = viewModel::togglePause,
            onOpen = { onOpenEvent(it.type, it.id) },
        ),
    )
}

// Live rows on top from memory, then stored history from Room. Rows present in both are drawn once.
@Composable
fun LiveScreen(state: LiveUiState, older: LazyPagingItems<FeedItem>, actions: LiveActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        FilterBar(state, actions)
        if (state.paused && state.heldCount > 0) {
            TextButton(onClick = actions.onTogglePause, modifier = Modifier.fillMaxWidth().testTag(LiveTags.HELD)) {
                Text(stringResource(R.string.live_held, state.heldCount))
            }
        }
        val liveKeys = remember(state.items) { state.items.mapTo(HashSet()) { it.key } }
        val historyEmpty = older.itemCount == 0 && older.loadState.refresh !is LoadState.Loading
        if (state.items.isEmpty() && historyEmpty) {
            EmptyFeed(state.filter)
            return
        }
        LazyColumn(Modifier.fillMaxSize().testTag(LiveTags.LIST), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(state.items, key = { "live:" + it.key }) { item ->
                FeedRow(item, onClick = { actions.onOpen(item) })
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            if (older.itemCount > 0) {
                item(key = "history-header") {
                    Text(
                        stringResource(R.string.live_history),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
            }
            items(count = older.itemCount, key = { index -> "old:" + (older.peek(index)?.key ?: index.toString()) }) { index ->
                val item = older[index]
                if (item != null && item.key !in liveKeys) {
                    FeedRow(item, onClick = { actions.onOpen(item) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun FilterBar(state: LiveUiState, actions: LiveActions) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.filter.search,
                onValueChange = actions.onSearch,
                modifier = Modifier.weight(1f).testTag(LiveTags.SEARCH),
                placeholder = { Text(stringResource(R.string.live_search_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )
            IconButton(onClick = actions.onTogglePause, modifier = Modifier.testTag(LiveTags.PAUSE)) {
                Icon(
                    if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = stringResource(if (state.paused) R.string.live_resume else R.string.live_pause),
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(EventType.entries) { type ->
                FilterChip(
                    selected = type in state.filter.types,
                    onClick = { actions.onToggleType(type) },
                    label = { Text(type.name) },
                    modifier = Modifier.testTag(LiveTags.chip(type)),
                )
            }
            items(state.clients) { ip ->
                val selected = state.filter.clientIp == ip
                FilterChip(
                    selected = selected,
                    onClick = { actions.onClient(if (selected) null else ip) },
                    label = { Text(ip, fontFamily = FontFamily.Monospace) },
                )
            }
        }
    }
}

@Composable
private fun EmptyFeed(filter: LiveFilter) {
    Box(Modifier.fillMaxSize().padding(32.dp).testTag(LiveTags.EMPTY), contentAlignment = Alignment.Center) {
        val filtered = filter.types.isNotEmpty() || filter.clientIp != null || filter.search.isNotBlank()
        Text(
            stringResource(if (filtered) R.string.live_empty_filtered else R.string.live_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
