package com.hotspothelper.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.core.model.settings.BlockedResponse
import com.hotspothelper.core.model.settings.OffloadHandling
import com.hotspothelper.core.model.settings.SnaplenMode
import com.hotspothelper.core.model.settings.ThemeChoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// Why a settings write was refused.
class InvalidSettingException(message: String) : IllegalArgumentException(message)

// User settings in DataStore. Reads re-validate stored values, so a corrupt file falls back to defaults.
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {
    val settings: Flow<AppSettings> = store.data.map(::decode)

    suspend fun current(): AppSettings = settings.first()

    // @param name String? - null or blank clears the override
    suspend fun setInterfaceOverride(name: String?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null && InterfaceName.parse(clean) == null) throw InvalidSettingException("'$clean' is not an interface name")
        store.edit { if (clean == null) it.remove(IFACE) else it[IFACE] = clean }
    }

    suspend fun setSnaplen(mode: SnaplenMode) {
        store.edit { it[SNAPLEN] = mode.name }
    }

    suspend fun setRotationMb(mb: Int) {
        setRanged(ROTATION, mb, AppSettings.ROTATION_RANGE_MB, "Rotation size")
    }

    suspend fun setRetentionTotalMb(mb: Int) {
        setRanged(RETENTION_MB, mb, AppSettings.RETENTION_RANGE_MB, "Storage limit")
    }

    suspend fun setRetentionDays(days: Int) {
        setRanged(RETENTION_DAYS, days, AppSettings.RETENTION_DAYS_RANGE, "Retention")
    }

    // @param servers List<String> - IP literals; empty means follow the phone's network
    suspend fun setUpstreamDns(servers: List<String>) {
        val parsed = servers.map { it.trim() }.filter { it.isNotEmpty() }.map { text ->
            IpAddress.parse(text) ?: throw InvalidSettingException("'$text' is not an IP address")
        }
        if (parsed.size > MAX_UPSTREAMS) throw InvalidSettingException("At most $MAX_UPSTREAMS servers")
        store.edit { prefs ->
            if (parsed.isEmpty()) prefs.remove(UPSTREAM) else prefs[UPSTREAM] = parsed.joinToString(",") { it.toCanonicalString() }
        }
    }

    suspend fun setOffloadHandling(handling: OffloadHandling) {
        store.edit { it[OFFLOAD] = handling.name }
    }

    suspend fun setBlockedResponse(response: BlockedResponse) {
        store.edit { it[BLOCKED_RESPONSE] = response.name }
    }

    suspend fun setNewDeviceAlerts(enabled: Boolean) {
        store.edit { it[NEW_DEVICE_ALERTS] = enabled }
    }

    suspend fun setAlwaysOnWatcher(enabled: Boolean) {
        store.edit { it[WATCHER] = enabled }
    }

    suspend fun setRootNoticeSeen() {
        store.edit { it[ROOT_NOTICE] = true }
    }

    // Records MACs that have been alerted on, so neither the watcher nor a capture alerts twice.
    // @param macs Collection<String> - lowercase MAC addresses
    // @return the ones not recorded before
    suspend fun markSeen(macs: Collection<String>): Set<String> {
        var fresh = emptySet<String>()
        store.edit { prefs ->
            val seen = prefs[SEEN_MACS].orEmpty()
            fresh = macs.toSet() - seen
            if (fresh.isNotEmpty()) prefs[SEEN_MACS] = seen + fresh
        }
        return fresh
    }

    suspend fun setTheme(theme: ThemeChoice) {
        store.edit { it[THEME] = theme.name }
    }

    private suspend fun setRanged(key: Preferences.Key<Int>, value: Int, range: IntRange, label: String) {
        if (value !in range) throw InvalidSettingException("$label must be between ${range.first} and ${range.last}")
        store.edit { it[key] = value }
    }

    internal companion object {
        const val MAX_UPSTREAMS = 4
        val IFACE = stringPreferencesKey("interface_override")
        val SNAPLEN = stringPreferencesKey("snaplen")
        val ROTATION = intPreferencesKey("rotation_mb")
        val RETENTION_MB = intPreferencesKey("retention_total_mb")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val UPSTREAM = stringPreferencesKey("upstream_dns")
        val OFFLOAD = stringPreferencesKey("offload_handling")
        val BLOCKED_RESPONSE = stringPreferencesKey("blocked_response")
        val THEME = stringPreferencesKey("theme")
        val NEW_DEVICE_ALERTS = booleanPreferencesKey("new_device_alerts")
        val WATCHER = booleanPreferencesKey("always_on_watcher")
        val ROOT_NOTICE = booleanPreferencesKey("root_notice_seen")
        val SEEN_MACS = stringSetPreferencesKey("seen_macs")

        // @param prefs Preferences - stored values, possibly from an older or tampered file
        fun decode(prefs: Preferences): AppSettings {
            val defaults = AppSettings()
            return AppSettings(
                interfaceOverride = prefs[IFACE]?.takeIf { InterfaceName.parse(it) != null },
                snaplen = enumOr(prefs[SNAPLEN], defaults.snaplen),
                rotationSizeMb = prefs[ROTATION]?.takeIf { it in AppSettings.ROTATION_RANGE_MB } ?: defaults.rotationSizeMb,
                retentionTotalMb = prefs[RETENTION_MB]?.takeIf { it in AppSettings.RETENTION_RANGE_MB } ?: defaults.retentionTotalMb,
                retentionDays = prefs[RETENTION_DAYS]?.takeIf { it in AppSettings.RETENTION_DAYS_RANGE } ?: defaults.retentionDays,
                upstreamDns = prefs[UPSTREAM].orEmpty().split(',').mapNotNull { IpAddress.parse(it)?.toCanonicalString() }
                    .take(MAX_UPSTREAMS),
                offloadHandling = enumOr(prefs[OFFLOAD], defaults.offloadHandling),
                blockedResponse = enumOr(prefs[BLOCKED_RESPONSE], defaults.blockedResponse),
                theme = enumOr(prefs[THEME], defaults.theme),
                newDeviceAlerts = prefs[NEW_DEVICE_ALERTS] ?: defaults.newDeviceAlerts,
                alwaysOnWatcher = prefs[WATCHER] ?: defaults.alwaysOnWatcher,
                rootNoticeSeen = prefs[ROOT_NOTICE] ?: defaults.rootNoticeSeen,
            )
        }

        inline fun <reified E : Enum<E>> enumOr(text: String?, fallback: E): E = enumValues<E>().firstOrNull { it.name == text } ?: fallback
    }
}
