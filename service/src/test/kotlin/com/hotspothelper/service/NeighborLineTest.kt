package com.hotspothelper.service

import com.hotspothelper.service.watcher.NeighborLine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NeighborLineTest {
    @Test
    fun joinsAreParsedAndEverythingElseIsIgnored() {
        assertEquals(
            "3c:22:fb:11:22:33" to "192.168.43.12",
            NeighborLine.parse("192.168.43.12 dev wlan2 lladdr 3C:22:FB:11:22:33 REACHABLE"),
        )
        assertEquals("3c:22:fb:11:22:33" to "fe80::1", NeighborLine.parse("fe80::1 dev wlan2 lladdr 3c:22:fb:11:22:33 router STALE"))
        assertNull(NeighborLine.parse("Deleted 192.168.43.12 dev wlan2 lladdr 3c:22:fb:11:22:33 STALE"))
        assertNull(NeighborLine.parse("192.168.43.9 dev wlan2  FAILED"))
        assertNull(NeighborLine.parse("192.168.43.9 dev wlan2 lladdr ff:ff:ff:ff:ff:ff PERMANENT"))
        assertNull(NeighborLine.parse("192.168.43.12 dev wlan2 lladdr 3c:22:fb:11:22:33'; reboot REACHABLE"))
        assertNull(NeighborLine.parse("su: permission denied"))
        assertNull(NeighborLine.parse(""))
    }
}
