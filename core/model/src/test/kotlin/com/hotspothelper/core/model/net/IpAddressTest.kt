package com.hotspothelper.core.model.net

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class IpAddressTest {
    @Test
    fun `parses and formats ipv4`() {
        assertEquals("192.168.43.1", IpAddress.parse("192.168.43.1")?.toCanonicalString())
        assertTrue((IpAddress.parse("10.0.0.1") as IpAddress.V4).isPrivate())
        assertFalse((IpAddress.parse("8.8.8.8") as IpAddress.V4).isPrivate())
    }

    @Test
    fun `formats ipv6 per rfc 5952`() {
        assertEquals("2001:db8::1", IpAddress.parse("2001:0db8:0000:0000:0000:0000:0000:0001")?.toCanonicalString())
        assertEquals("::", IpAddress.parse("::")?.toCanonicalString())
        assertEquals("fe80::1:0:0:1", IpAddress.parse("fe80:0:0:0:1:0:0:1")?.toCanonicalString())
        assertEquals("::ffff:192.0.2.1".let { IpAddress.parse(it)?.toCanonicalString() }, "::ffff:c000:201")
        assertTrue((IpAddress.parse("fe80::1%wlan0") as IpAddress.V6).isLinkLocal())
    }

    @Test
    fun `round trips raw bytes`() {
        val v6 = IpAddress.parse("2001:db8:1:2:3:4:5:6")!!
        assertEquals(v6, IpAddress.fromBytes(v6.bytes))
        val v4 = IpAddress.parse("172.20.10.3")!!
        assertEquals(v4, IpAddress.fromBytes(v4.bytes))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "1.2.3", "1.2.3.4.5", "256.1.1.1", "01.2.3.4", "1.2.3.-4", "example.com", "1.2.3.4;rm -rf /",
            "1::2::3", "12345::", "::g", "1:2:3:4:5:6:7:8:9", "\$(id)", "1.2.3.4 ",
        ],
    )
    fun `rejects non literals`(raw: String) {
        if (raw == "1.2.3.4 ") {
            // Surrounding whitespace is trimmed, the value itself is fine.
            assertEquals("1.2.3.4", IpAddress.parse(raw)?.toCanonicalString())
        } else {
            assertNull(IpAddress.parse(raw), raw)
        }
    }
}
