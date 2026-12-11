package com.hotspothelper.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.core.model.settings.BlockedResponse
import com.hotspothelper.core.model.settings.OffloadHandling
import com.hotspothelper.core.model.settings.SnaplenMode
import com.hotspothelper.core.model.settings.ThemeChoice
import com.hotspothelper.data.settings.InvalidSettingException
import com.hotspothelper.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val hotspot: HotspotStateSource,
) : ViewModel() {
    val settings: StateFlow<AppSettings> =
        repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AppSettings())

    // Validation messages from the repository, shown as a snackbar.
    private val _errors = Channel<String>(Channel.BUFFERED)
    val errors: Flow<String> = _errors.receiveAsFlow()

    fun setInterfaceOverride(text: String) = save {
        repository.setInterfaceOverride(text)
        hotspot.refresh()
    }

    fun setSnaplen(mode: SnaplenMode) = save { repository.setSnaplen(mode) }

    fun setRotationMb(text: String) = save { repository.setRotationMb(number(text)) }

    fun setRetentionTotalMb(text: String) = save { repository.setRetentionTotalMb(number(text)) }

    fun setRetentionDays(text: String) = save { repository.setRetentionDays(number(text)) }

    // @param text String - comma or space separated IP addresses; blank follows the phone's network
    fun setUpstreamDns(text: String) = save { repository.setUpstreamDns(text.split(',', ' ', '\n')) }

    fun setOffloadHandling(handling: OffloadHandling) = save { repository.setOffloadHandling(handling) }

    fun setBlockedResponse(response: BlockedResponse) = save { repository.setBlockedResponse(response) }

    fun setNewDeviceAlerts(enabled: Boolean) = save { repository.setNewDeviceAlerts(enabled) }

    fun setAlwaysOnWatcher(enabled: Boolean) = save { repository.setAlwaysOnWatcher(enabled) }

    fun setTheme(theme: ThemeChoice) = save { repository.setTheme(theme) }

    private fun number(text: String): Int = text.trim().toIntOrNull() ?: throw InvalidSettingException("Enter a whole number")

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: InvalidSettingException) {
                _errors.send(e.message.orEmpty())
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
