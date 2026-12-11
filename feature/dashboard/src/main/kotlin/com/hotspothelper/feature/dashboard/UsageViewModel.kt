package com.hotspothelper.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.data.event.DeviceUsage
import com.hotspothelper.data.event.EventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class UsagePeriod { TODAY, MONTH }

data class UsageUiState(
    val period: UsagePeriod = UsagePeriod.TODAY,
    val loading: Boolean = true,
    val devices: List<DeviceUsage> = emptyList(),
)

@HiltViewModel
class UsageViewModel @Inject constructor(private val events: EventRepository) : ViewModel() {
    private val period = MutableStateFlow(UsagePeriod.TODAY)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<UsageUiState> = period
        .flatMapLatest { p -> events.usageSince(startMicros(p)).map { UsageUiState(p, loading = false, devices = it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UsageUiState())

    fun select(p: UsagePeriod) {
        period.value = p
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val MICROS_PER_MILLI = 1_000L

        // Start of today or of this month, in the phone's time zone.
        fun startMicros(p: UsagePeriod): Long {
            val today = LocalDate.now()
            val day = if (p == UsagePeriod.MONTH) today.withDayOfMonth(1) else today
            return day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() * MICROS_PER_MILLI
        }
    }
}
