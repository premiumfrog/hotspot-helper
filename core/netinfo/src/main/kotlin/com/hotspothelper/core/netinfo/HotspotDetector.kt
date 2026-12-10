package com.hotspothelper.core.netinfo

import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr

// What the system reported about tethering at one moment.
// @param tethered Set<String>? - active tethered interface names from TETHER_STATE_CHANGED, null when unreadable
// @param apEnabling Boolean - the Wi-Fi AP reported "enabling"
// @param apEnabled Boolean? - the Wi-Fi AP reported "enabled"; null when unknown
data class TetherSnapshot(
    val tethered: Set<String>? = null,
    val apEnabling: Boolean = false,
    val apEnabled: Boolean? = null,
)

// Picks the hotspot interface from tether state and interface addresses.
// Pure so every vendor naming case can be unit tested.
object HotspotDetector {
    // Names vendors use for the soft-AP interface, in preference order.
    private val AP_NAME_PATTERNS = listOf(
        Regex("ap\\d+"),
        Regex("swlan\\d+"),
        Regex("softap\\d+"),
        Regex("wlan[1-9]\\d*"),
        Regex("wigig\\d+"),
    )

    // @param snapshot TetherSnapshot - broadcast-derived state
    // @param addresses List<InterfaceAddress> - current interface addresses
    // @param override InterfaceName? - Settings interface override
    fun detect(snapshot: TetherSnapshot, addresses: List<InterfaceAddress>, override: InterfaceName?): HotspotState {
        if (override != null) return stateFor(override, addresses, overridden = true) ?: HotspotState.Off

        val tethered = snapshot.tethered?.mapNotNull(InterfaceName::parse)
        val candidates = when {
            tethered != null -> tethered.sortedBy(::rank)
            // Tether list unavailable: fall back to AP-style names, but only when the AP is not known to be off.
            snapshot.apEnabled != false -> addresses.map(InterfaceAddress::iface)
                .distinct()
                .filter { rank(it) < AP_NAME_PATTERNS.size }
                .sortedBy(::rank)
            else -> emptyList()
        }
        candidates.firstNotNullOfOrNull { stateFor(it, addresses, overridden = false) }?.let { return it }

        val pending = snapshot.apEnabling || !tethered.isNullOrEmpty() || snapshot.apEnabled == true
        return if (pending) HotspotState.Starting else HotspotState.Off
    }

    private fun stateFor(iface: InterfaceName, addresses: List<InterfaceAddress>, overridden: Boolean): HotspotState.On? {
        val own = addresses.filter { it.iface == iface }
        val v4 = own.firstOrNull { entry ->
            val address = entry.address
            address is IpAddress.V4 &&
                address.isPrivate() &&
                address !in LINK_LOCAL_V4 &&
                address !in CGNAT_V4 &&
                entry.prefixLength in 1..MAX_V4_PREFIX
        } ?: return null
        val v6 = own.filter { it.address is IpAddress.V6 && !it.linkScope && !(it.address as IpAddress.V6).isLinkLocal() }
            .map(InterfaceAddress::network)
            .distinct()
        return HotspotState.On(
            iface = iface,
            subnet = v4.network,
            gateway = v4.address as IpAddress.V4,
            ipv6Prefixes = v6,
            overridden = overridden,
        )
    }

    private fun rank(name: InterfaceName): Int = AP_NAME_PATTERNS.indexOfFirst { it.matches(name.value) }.let {
        if (it < 0) AP_NAME_PATTERNS.size else it
    }

    // Android hands hotspot clients RFC 1918 space; link-local and carrier-grade NAT ranges belong to other links.
    private val LINK_LOCAL_V4 = requireNotNull(IpCidr.parse("169.254.0.0/16"))
    private val CGNAT_V4 = requireNotNull(IpCidr.parse("100.64.0.0/10"))

    // A /31 or /32 cannot hold clients.
    private const val MAX_V4_PREFIX = 30
}
