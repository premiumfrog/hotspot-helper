package com.hotspothelper.core.model.net

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NamesTest {
    @Test
    fun `interface names allow vendor variants only`() {
        listOf("wlan1", "ap0", "swlan0", "wlan2", "rndis0", "v4-wlan0", "br.lan").forEach {
            assertEquals(it, InterfaceName.parse(it)?.value)
        }
        listOf("", "wlan 1", "wlan1;id", "\$(reboot)", "a".repeat(16), "..", "wlan1\nx", "w/l").forEach {
            assertNull(InterfaceName.parse(it), it)
        }
    }

    @Test
    fun `domains are normalised and validated`() {
        assertEquals("ads.example.com", DomainName.parse("Ads.Example.COM.")?.value)
        assertNull(DomainName.parse("*.example.com"))
        assertNull(DomainName.parse("exa mple.com"))
        assertNull(DomainName.parse("-bad.com"))
        assertNull(DomainName.parse("1.2.3.4"))
        assertNull(DomainName.parse("a..b"))
        assertNull(DomainName.parse("x".repeat(64) + ".com"))
        assertNull(DomainName.parse("evil.com;reboot"))
    }

    @Test
    fun `suffix matching respects label boundaries`() {
        val parent = DomainName.parse("example.com")!!
        assertTrue(DomainName.parse("a.b.example.com")!!.isSameOrSubdomainOf(parent))
        assertTrue(parent.isSameOrSubdomainOf(parent))
        assertFalse(DomainName.parse("badexample.com")!!.isSameOrSubdomainOf(parent))
    }

    @Test
    fun `mac formatting and randomisation bit`() {
        val bytes = byteArrayOf(0x02, 0x11, 0x22, 0x33, 0x44, 0x55)
        assertEquals("02:11:22:33:44:55", MacAddress.format(bytes, 0))
        assertTrue(MacAddress.isLocallyAdministered("02:11:22:33:44:55"))
        assertFalse(MacAddress.isLocallyAdministered("a4:11:22:33:44:55"))
        assertNull(MacAddress.format(bytes, 1))
    }
}
