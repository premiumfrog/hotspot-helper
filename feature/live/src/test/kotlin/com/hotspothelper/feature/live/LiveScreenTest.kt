package com.hotspothelper.feature.live

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LiveScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val dns = FeedItem(1, EventType.DNS, 1, 1_000_000, "192.168.43.20", "ads.example.com", "A NOERROR", blocked = true)
    private val tls = FeedItem(2, EventType.TLS, 1, 2_000_000, "192.168.43.21", "api.example.org", "TLS 1.3 · h2")

    @Test
    fun rowsChipsSearchAndPauseRaiseActions() {
        var toggled: EventType? = null
        var search = ""
        var paused = false
        var opened: FeedItem? = null
        compose.setContent {
            LiveScreen(
                state = LiveUiState(items = listOf(tls, dns), clients = listOf("192.168.43.20")),
                older = flowOf(PagingData.empty<FeedItem>()).collectAsLazyPagingItems(),
                actions = LiveActions(
                    onToggleType = { toggled = it },
                    onSearch = { search = it },
                    onTogglePause = { paused = true },
                    onOpen = { opened = it },
                ),
            )
        }
        compose.onNodeWithText("ads.example.com").assertIsDisplayed()
        compose.onNodeWithText("blocked").assertIsDisplayed()
        compose.onNodeWithTag(LiveTags.chip(EventType.TLS)).performClick()
        assertEquals(EventType.TLS, toggled)
        compose.onNodeWithTag(LiveTags.SEARCH).performTextInput("ads")
        assertEquals("ads", search)
        compose.onNodeWithTag(LiveTags.PAUSE).performClick()
        assertEquals(true, paused)
        compose.onNodeWithText("api.example.org").performClick()
        assertEquals(tls, opened)
    }

    @Test
    fun pausedFeedOffersHeldEvents() {
        compose.setContent {
            LiveScreen(
                state = LiveUiState(items = listOf(dns), paused = true, heldCount = 12),
                older = flowOf(PagingData.empty<FeedItem>()).collectAsLazyPagingItems(),
                actions = LiveActions(),
            )
        }
        compose.onNodeWithText("12 new events. Tap to show.").assertIsDisplayed()
    }

    @Test
    fun emptyFeedExplainsWhatToDo() {
        compose.setContent {
            LiveScreen(LiveUiState(), flowOf(PagingData.empty<FeedItem>()).collectAsLazyPagingItems(), LiveActions())
        }
        compose.onNodeWithTag(LiveTags.EMPTY).assertIsDisplayed()
    }

    @Test
    fun windowCapsAndHoldsWhilePaused() {
        val window = LiveWindow(capacity = 3)
        window.add((1L..5L).map { dns.copy(id = it) })
        assertEquals(listOf(5L, 4L, 3L), window.items.map { it.id })
        window.pause()
        window.add(listOf(dns.copy(id = 6)))
        assertEquals(1, window.heldCount)
        assertEquals(listOf(5L, 4L, 3L), window.items.map { it.id })
        window.resume()
        assertEquals(listOf(6L, 5L, 4L), window.items.map { it.id })
    }

    @Test
    fun hexDumpShowsOffsetsBytesAndAscii() {
        val dump = HexDump.format("GET / HTTP/1.1\r\nHost".toByteArray())
        assertEquals("0000  47 45 54 20 2f 20 48 54  54 50 2f 31 2e 31 0d 0a  GET / HTTP/1.1..", dump.lines()[0])
        assertEquals(2, dump.lines().size)
    }
}
