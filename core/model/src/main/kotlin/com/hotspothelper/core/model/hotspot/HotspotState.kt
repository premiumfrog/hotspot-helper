package com.hotspothelper.core.model.hotspot

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr

// Current state of the phone's Wi-Fi hotspot as seen by the app.
// The service stops capture when this leaves On or the interface changes.
sealed interface HotspotState {
    data object Off : HotspotState

    // Tethering is reported active but no private subnet is confirmed yet.
    data object Starting : HotspotState

    // @param iface InterfaceName - hotspot interface
    // @param subnet IpCidr - IPv4 subnet handed to clients
    // @param gateway IpAddress - the phone's address on that subnet
    // @param ipv6Prefixes List<IpCidr> - global or ULA prefixes on the interface, may be empty
    // @param overridden Boolean - true when the interface came from the Settings override
    data class On(
        val iface: InterfaceName,
        val subnet: IpCidr,
        val gateway: IpAddress.V4,
        val ipv6Prefixes: List<IpCidr> = emptyList(),
        val overridden: Boolean = false,
    ) : HotspotState
}
