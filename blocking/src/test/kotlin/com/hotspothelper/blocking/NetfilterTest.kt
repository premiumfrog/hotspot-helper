package com.hotspothelper.blocking

import com.hotspothelper.blocking.netfilter.BlockPlan
import com.hotspothelper.blocking.netfilter.IptablesRuleBuilder
import com.hotspothelper.blocking.netfilter.NetfilterExecutor
import com.hotspothelper.blocking.netfilter.NetfilterStep
import com.hotspothelper.blocking.netfilter.OffloadSetting
import com.hotspothelper.blocking.netfilter.OffloadValue
import com.hotspothelper.blocking.netfilter.RuleCounterParser
import com.hotspothelper.blocking.netfilter.TeardownScript
import com.hotspothelper.blocking.netfilter.Watchdog
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.net.IpCidr
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.shell.CommandResult
import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.ShellCommand
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class NetfilterTest {
    private val iface = requireNotNull(InterfaceName.parse("wlan1"))
    private val plan = BlockPlan(
        iface = iface,
        hostRules = listOf(
            ValidatedRule.Host(7, requireNotNull(IpCidr.parse("203.0.113.0/24")), null),
            ValidatedRule.Host(8, requireNotNull(IpCidr.parse("198.51.100.9/32")), IpAddress.parse("192.168.43.20")),
            ValidatedRule.Host(9, requireNotNull(IpCidr.parse("2001:db8:ff::/48")), null),
        ),
        dohProviders = listOf(requireNotNull(IpAddress.parse("1.1.1.1")), requireNotNull(IpAddress.parse("2606:4700:4700::1111"))),
    )

    private fun render(steps: List<NetfilterStep>) = steps.map { step ->
        when (step) {
            is NetfilterStep.EnsureJump -> "${step.check.render()} || ${step.command.render()}"
            is NetfilterStep.Run -> step.command.render() + if (step.mayFail) " [may fail]" else ""
            is NetfilterStep.RepeatUntilFail -> "repeat ${step.command.render()}"
            is NetfilterStep.Fallback -> "${step.command.render()} || ${step.fallback?.render()}"
        }
    }

    @Test
    fun `apply produces the golden IPv4 and IPv6 command list`() {
        val set = IptablesRuleBuilder.apply(plan)
        val expected = listOf(
            "iptables -w -t filter -N HH_FWD [may fail]",
            "iptables -w -t filter -F HH_FWD",
            "iptables -w -t filter -A HH_FWD -p udp --dport 443 -j DROP",
            "iptables -w -t filter -A HH_FWD -p udp --dport 853 -j DROP",
            "iptables -w -t filter -A HH_FWD -p tcp --dport 853 -j DROP",
            "iptables -w -t filter -A HH_FWD -d 1.1.1.1 -m comment --comment hh-doh -j DROP",
            "iptables -w -t filter -A HH_FWD -d 203.0.113.0/24 -m comment --comment hh-rule-7 -j DROP",
            "iptables -w -t filter -A HH_FWD -s 192.168.43.20 -d 198.51.100.9/32 -m comment --comment hh-rule-8 -j DROP",
            "iptables -w -t filter -C FORWARD -i wlan1 -j HH_FWD || iptables -w -t filter -I FORWARD 1 -i wlan1 -j HH_FWD",
            "iptables -w -t nat -N HH_NAT [may fail]",
            "iptables -w -t nat -F HH_NAT",
            "iptables -w -t nat -A HH_NAT -p udp --dport 53 -j REDIRECT --to-ports 5353",
            "iptables -w -t nat -A HH_NAT -p tcp --dport 53 -j REDIRECT --to-ports 5353",
            "iptables -w -t nat -C PREROUTING -i wlan1 -j HH_NAT || iptables -w -t nat -I PREROUTING 1 -i wlan1 -j HH_NAT",
            "ip6tables -w -t filter -N HH_FWD [may fail]",
            "ip6tables -w -t filter -F HH_FWD",
            "ip6tables -w -t filter -A HH_FWD -p udp --dport 443 -j DROP",
            "ip6tables -w -t filter -A HH_FWD -p udp --dport 853 -j DROP",
            "ip6tables -w -t filter -A HH_FWD -p tcp --dport 853 -j DROP",
            "ip6tables -w -t filter -A HH_FWD -d 2606:4700:4700::1111 -m comment --comment hh-doh -j DROP",
            "ip6tables -w -t filter -A HH_FWD -d 2001:db8:ff::/48 -m comment --comment hh-rule-9 -j DROP",
            "ip6tables -w -t filter -C FORWARD -i wlan1 -j HH_FWD || ip6tables -w -t filter -I FORWARD 1 -i wlan1 -j HH_FWD",
        )
        assertEquals(expected, render(set.main))
        assertEquals(
            listOf(
                "ip6tables -w -t nat -N HH_NAT [may fail]",
                "ip6tables -w -t nat -F HH_NAT",
                "ip6tables -w -t nat -A HH_NAT -p udp --dport 53 -j REDIRECT --to-ports 5353",
                "ip6tables -w -t nat -A HH_NAT -p tcp --dport 53 -j REDIRECT --to-ports 5353",
                "ip6tables -w -t nat -C PREROUTING -i wlan1 -j HH_NAT || ip6tables -w -t nat -I PREROUTING 1 -i wlan1 -j HH_NAT",
            ),
            render(set.v6Nat),
        )
    }

    @Test
    fun `device rules match the MAC first and fall back to the IP only when the kernel lacks it`() = runTest {
        val devices = BlockPlan(
            iface = iface,
            deviceRules = listOf(
                ValidatedRule.Device(4, "3c:22:fb:45:10:7e", IpAddress.parse("192.168.43.57")),
                ValidatedRule.Device(5, "a4:83:e7:12:9c:01", null),
            ),
            dohProviders = emptyList(),
        )
        val withMac = FakeNetfilter()
        NetfilterExecutor(withMac).apply(IptablesRuleBuilder.apply(devices))
        assertEquals(
            listOf(
                "-m mac --mac-source 3c:22:fb:45:10:7e -m comment --comment hh-rule-4 -j DROP",
                "-m mac --mac-source a4:83:e7:12:9c:01 -m comment --comment hh-rule-5 -j DROP",
            ),
            withMac.chain("iptables", "filter", "HH_FWD")?.filter { "hh-rule" in it },
        )

        val noMac = FakeNetfilter()
        val runner = object : CommandRunner by noMac {
            override suspend fun run(command: ShellCommand): CommandResult =
                if ("--mac-source" in command.argv) CommandResult(1, emptyList(), listOf("no mac match")) else noMac.run(command)
        }
        NetfilterExecutor(runner).apply(IptablesRuleBuilder.apply(devices))
        assertEquals(
            listOf("-s 192.168.43.57 -m comment --comment hh-rule-4 -j DROP"),
            noMac.chain("iptables", "filter", "HH_FWD")?.filter { "hh-rule" in it },
        )
        // No IPv6 fallback address: the rule is skipped there rather than stopping block mode.
        assertEquals(emptyList<String>(), noMac.chain("ip6tables", "filter", "HH_FWD")?.filter { "hh-rule" in it })
    }

    @Test
    fun `teardown produces the golden command list`() {
        val v4 = render(IptablesRuleBuilder.teardown(iface)).take(6)
        assertEquals(
            listOf(
                "repeat iptables -w -t nat -D PREROUTING -i wlan1 -j HH_NAT",
                "repeat iptables -w -t filter -D FORWARD -i wlan1 -j HH_FWD",
                "iptables -w -t nat -F HH_NAT [may fail]",
                "iptables -w -t nat -X HH_NAT [may fail]",
                "iptables -w -t filter -F HH_FWD [may fail]",
                "iptables -w -t filter -X HH_FWD [may fail]",
            ),
            v4,
        )
    }

    @Test
    fun `applying twice leaves one jump per chain and the same rules`() = runTest {
        val fake = FakeNetfilter()
        val executor = NetfilterExecutor(fake)
        executor.apply(IptablesRuleBuilder.apply(plan))
        val first = fake.tables.mapValues { (_, chains) -> chains.mapValues { it.value.toList() } }
        val report = executor.apply(IptablesRuleBuilder.apply(plan))
        assertTrue(report.ipv6DnsRedirected)
        assertEquals(first, fake.tables.mapValues { (_, chains) -> chains.mapValues { it.value.toList() } })
        listOf("iptables", "ip6tables").forEach { bin ->
            assertEquals(1, fake.chain(bin, "nat", "PREROUTING")!!.count { it.endsWith("-j HH_NAT") })
            assertEquals("-i wlan1 -j HH_FWD", fake.chain(bin, "filter", "FORWARD")!!.first())
        }
    }

    @Test
    fun `teardown restores the original tables and is safe to repeat`() = runTest {
        val fake = FakeNetfilter()
        val original = fake.tables.mapValues { (_, chains) -> chains.mapValues { it.value.toList() } }
        val executor = NetfilterExecutor(fake)
        executor.apply(IptablesRuleBuilder.apply(plan))
        // A duplicate jump left by an older build is removed too.
        fake.run(IptablesRuleBuilder.apply(plan).main.filterIsInstance<NetfilterStep.EnsureJump>().first().command)
        executor.teardown(IptablesRuleBuilder.teardown(iface))
        assertEquals(original, fake.tables.mapValues { (_, chains) -> chains.mapValues { it.value.toList() } })
        executor.teardown(IptablesRuleBuilder.teardown(iface))
        assertEquals(original, fake.tables.mapValues { (_, chains) -> chains.mapValues { it.value.toList() } })
    }

    @Test
    fun `kernels without IPv6 NAT drop IPv6 DNS instead`() = runTest {
        val fake = FakeNetfilter(ipv6NatSupported = false)
        val report = NetfilterExecutor(fake).apply(IptablesRuleBuilder.apply(plan))
        assertFalse(report.ipv6DnsRedirected)
        val v6 = fake.chain("ip6tables", "filter", "HH_FWD")!!
        assertTrue("-p udp --dport 53 -j DROP" in v6 && "-p tcp --dport 53 -j DROP" in v6)
    }

    @Test
    fun `invalid inputs never reach a command`() {
        assertNull(InterfaceName.parse("wlan1; rm -rf /"))
        assertNull(InterfaceName.parse("\$(id)"))
        assertThrows<IllegalArgumentException> { BlockPlan(iface, resolverPort = 53) }
        assertThrows<IllegalArgumentException> { Watchdog.command(1234, "com.x;reboot", "/s", "/p") }
        assertThrows<IllegalArgumentException> { Watchdog.command(0, "com.hotspothelper", "/s", "/p") }
    }

    @Test
    fun `teardown script carries the interface, quoted paths and offload restore`() {
        val script = TeardownScript.render(
            iface,
            "/data/user/0/com.hotspothelper/no_backup/run/tcpdump.pid",
            "/data/x y/block.active",
            OffloadValue.Unset,
        )
        assertTrue(script.startsWith("#!/system/bin/sh"))
        assertTrue("repeat_until_fail iptables -w -t nat -D PREROUTING -i wlan1 -j HH_NAT" in script)
        assertTrue("repeat_until_fail ip6tables -w -t filter -D FORWARD -i wlan1 -j HH_FWD" in script)
        assertTrue("settings delete global tether_offload_disabled" in script)
        assertTrue("rm -f '/data/x y/block.active'" in script)
        assertTrue(script.lines().last { it.isNotBlank() }.startsWith("rm -f"))
        val keep = TeardownScript.render(iface, "/p/run/tcpdump.pid", "/m", null)
        assertFalse("settings" in keep)
    }

    @Test
    fun `watchdog passes values as positional parameters in the background`() {
        val command = Watchdog.command(4242, "com.hotspothelper", "/data/run/teardown.sh", "/data/run/watchdog.pid")
        assertEquals(listOf("setsid", "sh", "-c"), command.argv.take(3))
        assertEquals(
            listOf("hh-watchdog", "4242", "com.hotspothelper", "/data/run/teardown.sh", "/data/run/watchdog.pid"),
            command.argv.drop(4),
        )
        assertTrue(command.render().endsWith("</dev/null >/dev/null 2>&1 &"))
        assertFalse(command.argv[3].contains("4242"))
    }

    @Test
    fun `offload values parse strictly`() {
        assertEquals(OffloadValue.Unset, OffloadSetting.parse(listOf("null")))
        assertEquals(OffloadValue.Value(0), OffloadSetting.parse(listOf("0")))
        assertNull(OffloadSetting.parse(listOf("1; reboot")))
        assertNull(OffloadSetting.parse(emptyList()))
        assertEquals(
            listOf("settings", "put", "global", "tether_offload_disabled", "0"),
            OffloadSetting.restoreCommand(OffloadValue.Value(0)).argv,
        )
    }

    @Test
    fun `rule hit counters are summed across families`() {
        val v4 = listOf(
            "Chain HH_FWD (1 references)",
            "    pkts      bytes target     prot opt in     out     source               destination",
            "      12      720 DROP       all  --  *      *       0.0.0.0/0            203.0.113.0/24       /* hh-rule-7 */",
            "       4      240 DROP       all  --  *      *       0.0.0.0/0            1.1.1.1              /* hh-doh */",
        )
        val v6 = listOf("       3      300 DROP       all      *      *       ::/0                 2001:db8:ff::/48     /* hh-rule-7 */")
        assertEquals(mapOf(7L to 15L), RuleCounterParser.parse(listOf(v4, v6)))
    }
}
