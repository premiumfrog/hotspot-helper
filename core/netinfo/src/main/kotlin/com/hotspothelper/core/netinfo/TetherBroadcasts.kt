package com.hotspothelper.core.netinfo

import android.content.Intent

// Hidden-API broadcast names and extras for tethering and the Wi-Fi AP.
// They are stable across Android 10-15 but not public, so reads are defensive.
internal object TetherBroadcasts {
    const val ACTION_TETHER_STATE_CHANGED = "android.net.conn.TETHER_STATE_CHANGED"
    const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    private const val EXTRA_ACTIVE_TETHER = "tetherArray"
    private const val EXTRA_AP_STATE = "wifi_state"
    private const val AP_STATE_DISABLED = 11
    private const val AP_STATE_ENABLING = 12
    private const val AP_STATE_ENABLED = 13

    // Active tethered interface names, or null when the extra is missing.
    // @param intent Intent? - sticky TETHER_STATE_CHANGED intent
    fun activeTethered(intent: Intent?): Set<String>? =
        runCatching { intent?.getStringArrayListExtra(EXTRA_ACTIVE_TETHER)?.toSet() }.getOrNull()

    // Applies a WIFI_AP_STATE_CHANGED intent to the snapshot.
    // @param snapshot TetherSnapshot - current snapshot
    // @param intent Intent? - AP state intent
    fun applyApState(snapshot: TetherSnapshot, intent: Intent?): TetherSnapshot {
        val state = intent?.getIntExtra(EXTRA_AP_STATE, -1) ?: -1
        return when (state) {
            AP_STATE_ENABLING -> snapshot.copy(apEnabling = true, apEnabled = false)
            AP_STATE_ENABLED -> snapshot.copy(apEnabling = false, apEnabled = true)
            AP_STATE_DISABLED -> snapshot.copy(apEnabling = false, apEnabled = false)
            else -> snapshot
        }
    }
}
