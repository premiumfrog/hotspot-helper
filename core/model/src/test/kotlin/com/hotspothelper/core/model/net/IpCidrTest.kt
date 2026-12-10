package com.hotspothelper.core.model.net

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IpCidrTest {
    @Test
    fun `normalises host bits and matches members`() {
        val cidr = IpCidr.parse("192.168.43.7/24")!!
        assertEquals("192.168.43.0/24", cidr.toString())
        assertTrue(IpAddress.parse("192.168.43.200")!! in cidr)
        assertFalse(IpAddress.parse("192.168.44.1")!! in cidr)
        assertFalse(IpAddress.parse("::1")!! in cidr)
    }

    @Test
    fun `handles ipv6 prefixes across the 64 bit boundary`() {
        val cidr = IpCidr.parse("2001:db8:aa::/48")!!
        assertTrue(IpAddress.parse("2001:db8:aa:1::5")!! in cidr)
        assertFalse(IpAddress.parse("2001:db8:ab::1")!! in cidr)
        val narrow = IpCidr.parse("2001:db8::1:0/112")!!
        assertTrue(IpAddress.parse("2001:db8::1:ffff")!! in narrow)
        assertFalse(IpAddress.parse("2001:db8::2:0")!! in narrow)
    }

    @Test
    fun `bare address is a host route`() {
        assertEquals("1.1.1.1/32", IpCidr.parse("1.1.1.1").toString())
        assertEquals("2606:4700::1111/128", IpCidr.parse("2606:4700::1111").toString())
    }

    @Test
    fun `rejects malformed input`() {
        listOf("1.2.3.4/33", "1.2.3.4/", "1.2.3.4/-1", "::/129", "a/8", "1.2.3.4/8/8", "10.0.0.0/8 -j ACCEPT").forEach {
            assertNull(IpCidr.parse(it), it)
        }
    }
}
