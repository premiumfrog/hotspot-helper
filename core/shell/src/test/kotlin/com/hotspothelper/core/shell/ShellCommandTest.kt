package com.hotspothelper.core.shell

import com.hotspothelper.core.model.net.InterfaceName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ShellCommandTest {
    @Test
    fun `safe words stay bare and everything else is single quoted`() {
        assertEquals("iptables -w -t nat -N HH_NAT", ShellCommand.of("iptables", "-w", "-t", "nat", "-N", "HH_NAT").render())
        assertEquals("echo 'a b' '\$(id)' 'it'\\''s' ''", ShellCommand.of("echo", "a b", "\$(id)", "it's", "").render())
        assertEquals("sleep 2 </dev/null >/dev/null 2>&1 &", ShellCommand(listOf("sleep", "2"), background = true).render())
        assertThrows<IllegalArgumentException> { ShellCommand.of("echo", "a\u0000b") }
    }

    @Test
    fun `tcpdump vector round trips through the privileged check`() {
        val argv = TcpdumpArguments.build(File("/data/app/x/lib/arm64/libtcpdump.so"), InterfaceName.parse("wlan1")!!, 256)
        assertEquals(listOf("/data/app/x/lib/arm64/libtcpdump.so", "-i", "wlan1", "-n", "-U", "-s", "256", "-w", "-"), argv)
        assertNull(TcpdumpArguments.check(argv))
    }

    @Test
    fun `privileged check rejects anything else`() {
        val good = TcpdumpArguments.build(File("/data/app/x/lib/arm64/libtcpdump.so"), InterfaceName.parse("ap0")!!, 262_144)
        listOf(
            good.toMutableList().apply { this[0] = "/system/bin/sh" },
            good.toMutableList().apply { this[0] = "/data/../system/libtcpdump.so" },
            good.toMutableList().apply { this[2] = "ap0;reboot" },
            good.toMutableList().apply { this[6] = "999999999" },
            good.toMutableList().apply { this[8] = "/sdcard/out.pcap" },
            good + "-z",
        ).forEach { assertNotNull(TcpdumpArguments.check(it), it.toString()) }
        assertTrue(TcpdumpArguments.checkPidFile("/data/user/0/com.hotspothelper/no_backup/run/tcpdump.pid"))
        assertTrue(!TcpdumpArguments.checkPidFile("/data/local/tmp/../run/tcpdump.pid"))
        assertTrue(!TcpdumpArguments.checkPidFile("/etc/passwd"))
    }

    @Test
    fun `binary check distinguishes not bundled, missing, mismatch and ok`(
        @TempDir dir: File,
    ) {
        val file = File(dir, "libtcpdump.so").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val hash = BinaryVerifier.sha256(file)
        assertEquals(BinaryStatus.NotBundled, BinaryVerifier.verify(file, ""))
        assertTrue(BinaryVerifier.verify(File(dir, "nope"), hash) is BinaryStatus.Missing)
        assertTrue(BinaryVerifier.verify(file, "00".repeat(32)) is BinaryStatus.ChecksumMismatch)
        assertEquals(BinaryStatus.Ok(file.path, hash), BinaryVerifier.verify(file, hash.uppercase()))
    }
}
