package com.hotspothelper.core.model.settings

// Capture length per packet.
// HEADERS keeps long sessions small at the cost of payload beyond the first 256 bytes.
enum class SnaplenMode(val bytes: Int) { FULL(262_144), HEADERS(256) }

// What block mode does with Android's tethering offload.
enum class OffloadHandling { DISABLE_DURING_BLOCK_MODE, LEAVE_UNCHANGED }

// How the block-mode resolver answers a blocked name.
enum class BlockedResponse { ZERO_ADDRESS, NXDOMAIN }

// App colors. SYSTEM follows the phone's light/dark setting, using wallpaper colors on Android 12+.
// RED_LIGHT is red on black only, to keep night vision in the dark.
enum class ThemeChoice { SYSTEM, DARK, LIGHT, BLACK, RED_LIGHT }

// User settings, persisted in DataStore.
// @param interfaceOverride String? - forces the hotspot interface when detection picks the wrong one
// @param upstreamDns List<String> - empty means use the phone's current network DNS
// @param alwaysOnWatcher Boolean - root watcher for new devices outside captures; keeps a notification up
// @param rootNoticeSeen Boolean - the first-launch "requires root" notice was dismissed
data class AppSettings(
    val interfaceOverride: String? = null,
    val snaplen: SnaplenMode = SnaplenMode.FULL,
    val rotationSizeMb: Int = DEFAULT_ROTATION_MB,
    val retentionTotalMb: Int = DEFAULT_RETENTION_MB,
    val retentionDays: Int = DEFAULT_RETENTION_DAYS,
    val upstreamDns: List<String> = emptyList(),
    val offloadHandling: OffloadHandling = OffloadHandling.DISABLE_DURING_BLOCK_MODE,
    val blockedResponse: BlockedResponse = BlockedResponse.ZERO_ADDRESS,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val newDeviceAlerts: Boolean = true,
    val alwaysOnWatcher: Boolean = false,
    val rootNoticeSeen: Boolean = false,
) {
    companion object {
        const val DEFAULT_ROTATION_MB = 50
        const val DEFAULT_RETENTION_MB = 2048
        const val DEFAULT_RETENTION_DAYS = 30
        const val LOW_STORAGE_GUARD_MB = 500
        val ROTATION_RANGE_MB = 5..1024
        val RETENTION_RANGE_MB = 100..65_536
        val RETENTION_DAYS_RANGE = 1..365
    }
}
