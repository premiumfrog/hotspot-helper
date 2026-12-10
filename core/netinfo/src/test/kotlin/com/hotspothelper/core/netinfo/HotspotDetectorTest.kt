package com.hotspothelper.core.netinfo

import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpCidr
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HotspotDetectorTest {
    private val ipOutput = listOf(
        "1: lo    inet 127.0.0.1/8 scope host lo\\       valid_lft forever preferred_lft forever",
        "30: wlan0    inet 10.0.0.23/24 brd 10.0.0.255 scope global wlan0\\       valid_lft forever preferred_lft forever",
        "35: rmnet_data0    inet 100.81.2.4/30 scope global rmnet_data0\\       valid_lft forever preferred_lft forever",
        "42: wlan1    inet 192.168.43.1/24 brd 192.168.43.255 scope global wlan1\\       valid_lft forever preferred_lft forever",
        "42: wlan1    inet6 fe80::1c2a:3bff:fe4d:5e6f/64 scope link \\       valid_lft forever preferred_lft forever",
        "42: wlan1    inet6 2001:db8:1::1/64 scope global \\       valid_lft forever preferred_lft forever",
        "garbage line",
        "7: eth0@if3    inet 999.1.1.1/24 scope global eth0",
        "8: bad;name    inet 10.1.1.1/24 scope global x",
    )
    private val addresses = IpAddrParser.parse(ipOutput)

    @Test
    fun `parser keeps valid lines and skips malformed ones`() {
        assertEquals(6, addresses.size)
        assertTrue(addresses.single { it.address.toString() == "fe80::1c2a:3bff:fe4d:5e6f" }.linkScope)
        assertEquals(IpCidr.parse("192.168.43.0/24"), addresses.single { it.address.toString() == "192.168.43.1" }.network)
    }

    @Test
    fun `tethered interface with a private subnet is on`() {
        val state = HotspotDetector.detect(TetherSnapshot(tethered = setOf("wlan1")), addresses, null) as HotspotState.On
        assertEquals("wlan1", state.iface.value)
        assertEquals(IpCidr.parse("192.168.43.0/24"), state.subnet)
        assertEquals("192.168.43.1", state.gateway.toString())
        assertEquals(listOf(IpCidr.parse("2001:db8:1::/64")), state.ipv6Prefixes)
    }

    @Test
    fun `tethered interface without an address yet is starting`() {
        assertEquals(HotspotState.Starting, HotspotDetector.detect(TetherSnapshot(tethered = setOf("ap0")), addresses, null))
        assertEquals(
            HotspotState.Starting,
            HotspotDetector.detect(TetherSnapshot(tethered = emptySet(), apEnabling = true), addresses, null),
        )
    }

    @Test
    fun `nothing tethered is off and never picks the station interface`() {
        assertEquals(HotspotState.Off, HotspotDetector.detect(TetherSnapshot(tethered = emptySet()), addresses, null))
        assertEquals(HotspotState.Off, HotspotDetector.detect(TetherSnapshot(tethered = setOf("wlan0;rm")), addresses, null))
    }

    @Test
    fun `unknown tether list falls back to AP style names unless the AP is off`() {
        assertTrue(HotspotDetector.detect(TetherSnapshot(tethered = null), addresses, null) is HotspotState.On)
        assertEquals(HotspotState.Off, HotspotDetector.detect(TetherSnapshot(tethered = null, apEnabled = false), addresses, null))
    }

    @Test
    fun `override wins and is marked overridden, a missing override is off`() {
        val state = HotspotDetector.detect(TetherSnapshot(), addresses, InterfaceName.parse("wlan1")) as HotspotState.On
        assertTrue(state.overridden)
        assertEquals(
            HotspotState.Off,
            HotspotDetector.detect(TetherSnapshot(tethered = setOf("wlan1")), addresses, InterfaceName.parse("ap9")),
        )
    }

    @Test
    fun `cgnat or public uplink addresses are not mistaken for the hotspot`() {
        val state = HotspotDetector.detect(TetherSnapshot(tethered = setOf("rmnet_data0", "wlan1")), addresses, null) as HotspotState.On
        assertEquals("wlan1", state.iface.value)
    }
}
