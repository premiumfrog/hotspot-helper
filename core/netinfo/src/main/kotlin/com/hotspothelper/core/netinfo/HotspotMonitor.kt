package com.hotspothelper.core.netinfo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.port.HotspotStateSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject
import javax.inject.Singleton

// Publishes the hotspot state as a StateFlow.
// Broadcast receivers are registered only while someone collects, so nothing leaks when the UI and service are gone.
@Singleton
class HotspotMonitor internal constructor(
    private val broadcasts: Flow<TetherSnapshot>,
    private val addresses: InterfaceAddressSource,
    scope: CoroutineScope,
) : HotspotStateSource {
    @Inject constructor(
        @ApplicationContext context: Context,
        addresses: InterfaceAddressSource,
    ) : this(
        tetherBroadcasts(context),
        addresses,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    private val override = MutableStateFlow<InterfaceName?>(null)
    private val refreshTicks = MutableStateFlow(0L)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val state: StateFlow<HotspotState> = combine(broadcasts, override, refreshTicks) { snapshot, iface, _ -> snapshot to iface }
        .transformLatest { (snapshot, iface) ->
            // Addresses can appear a moment after the tether broadcast, so poll briefly while Starting.
            var attempt = 0
            while (true) {
                val result = HotspotDetector.detect(snapshot, addresses.read(), iface)
                emit(result)
                if (result != HotspotState.Starting || attempt++ >= STARTING_POLL_ATTEMPTS) break
                delay(STARTING_POLL_INTERVAL_MS)
            }
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HotspotState.Off)

    // Applies the Settings interface override; null means automatic detection.
    // @param iface InterfaceName? - interface to use instead of detection
    fun setOverride(iface: InterfaceName?) {
        override.value = iface
    }

    override fun refresh() {
        refreshTicks.value = refreshTicks.value + 1
    }

    private companion object {
        const val STARTING_POLL_ATTEMPTS = 30
        const val STARTING_POLL_INTERVAL_MS = 1_000L
        const val STOP_TIMEOUT_MS = 5_000L

        // Sticky broadcasts deliver the current state immediately on registration.
        fun tetherBroadcasts(context: Context): Flow<TetherSnapshot> = callbackFlow {
            var snapshot = TetherSnapshot()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    snapshot = when (intent.action) {
                        TetherBroadcasts.ACTION_TETHER_STATE_CHANGED -> snapshot.copy(tethered = TetherBroadcasts.activeTethered(intent))
                        TetherBroadcasts.ACTION_WIFI_AP_STATE_CHANGED -> TetherBroadcasts.applyApState(snapshot, intent)
                        else -> snapshot
                    }
                    trySend(snapshot)
                }
            }
            val filter = IntentFilter().apply {
                addAction(TetherBroadcasts.ACTION_TETHER_STATE_CHANGED)
                addAction(TetherBroadcasts.ACTION_WIFI_AP_STATE_CHANGED)
            }
            // System broadcasts still arrive with NOT_EXPORTED; other apps cannot spoof them.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            trySend(snapshot)
            awaitClose { context.unregisterReceiver(receiver) }
        }
    }
}
