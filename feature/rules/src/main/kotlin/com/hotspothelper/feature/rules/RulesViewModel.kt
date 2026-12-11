package com.hotspothelper.feature.rules

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.rule.BlockRule
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.core.model.rule.RuleSchedule
import com.hotspothelper.data.rule.AddRuleResult
import com.hotspothelper.data.rule.ImportResult
import com.hotspothelper.data.rule.RuleRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

data class RulesUiState(val loading: Boolean = true, val rules: List<BlockRule> = emptyList()) {
    val enabledCount: Int get() = rules.count { it.enabled }
}

// One-off results shown as a snackbar.
sealed interface RulesEvent {
    data object Added : RulesEvent

    data object Duplicate : RulesEvent

    data class Invalid(val message: String) : RulesEvent

    data class Imported(val result: ImportResult) : RulesEvent

    data object ImportFailed : RulesEvent
}

@HiltViewModel
class RulesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rules: RuleRepository,
) : ViewModel() {
    val state: StateFlow<RulesUiState> = rules.observeAll()
        .map { RulesUiState(loading = false, rules = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RulesUiState())

    private val _events = Channel<RulesEvent>(Channel.BUFFERED)
    val events: Flow<RulesEvent> = _events.receiveAsFlow()

    // Validation happens in the repository; this only reports the outcome.
    fun add(kind: RuleKind, value: String, scope: String, schedule: RuleSchedule? = null) {
        viewModelScope.launch {
            val event = when (val result = rules.add(kind, value, scope, schedule)) {
                is AddRuleResult.Added -> RulesEvent.Added
                AddRuleResult.Duplicate -> RulesEvent.Duplicate
                is AddRuleResult.Invalid -> RulesEvent.Invalid(result.message)
            }
            _events.send(event)
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { rules.setEnabled(id, enabled) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { rules.delete(id) }
    }

    fun clear() {
        viewModelScope.launch { rules.clear() }
    }

    // @param uri Uri - document picked by the user; its contents are untrusted
    fun importHosts(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { rules.importHosts(it) }
                        ?: throw IOException("File could not be opened")
                }
            }
            _events.send(result.fold(onSuccess = { RulesEvent.Imported(it) }, onFailure = { RulesEvent.ImportFailed }))
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
