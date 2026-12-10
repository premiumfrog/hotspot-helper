package com.hotspothelper.feature.live

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.data.event.EventDetail
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.rule.AddRuleResult
import com.hotspothelper.data.rule.RuleRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// What happened after "Add to blocklist".
enum class BlockOutcome { ADDED, ALREADY_BLOCKED, INVALID }

// @param hex String? - hex dump of the source packet, null when the capture file is gone
data class EventDetailUiState(
    val loading: Boolean = true,
    val detail: EventDetail? = null,
    val hex: String? = null,
    val blockOutcome: BlockOutcome? = null,
) {
    // Name a domain rule would block: DNS query name, HTTP host or TLS SNI.
    val blockableName: String?
        get() = when (val d = detail) {
            is EventDetail.Dns -> d.event.qname
            is EventDetail.Http -> d.event.host?.substringBefore(':')
            is EventDetail.Tls -> d.event.sni
            null -> null
        }?.takeIf { it.isNotBlank() }
}

@HiltViewModel
class EventDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val events: EventRepository,
    private val rules: RuleRepository,
) : ViewModel() {
    // Route arguments come from inside the app but are still parsed defensively.
    private val type = EventType.entries.firstOrNull { it.name == savedState.get<String>(LiveRoutes.ARG_TYPE) }
    private val id = savedState.get<String>(LiveRoutes.ARG_ID)?.toLongOrNull()

    private val _state = MutableStateFlow(EventDetailUiState())
    val state: StateFlow<EventDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val detail = if (type != null && id != null) events.detail(type, id) else null
            val raw = detail?.ref?.let { ref -> events.rawPacket(detail.sessionId, ref) }
            _state.value = EventDetailUiState(loading = false, detail = detail, hex = raw?.let(HexDump::format))
        }
    }

    fun addToBlocklist() {
        val name = _state.value.blockableName ?: return
        viewModelScope.launch {
            val outcome = when (rules.add(RuleKind.DOMAIN, name, null)) {
                is AddRuleResult.Added -> BlockOutcome.ADDED
                AddRuleResult.Duplicate -> BlockOutcome.ALREADY_BLOCKED
                is AddRuleResult.Invalid -> BlockOutcome.INVALID
            }
            _state.update { it.copy(blockOutcome = outcome) }
        }
    }

    fun outcomeShown() = _state.update { it.copy(blockOutcome = null) }
}
