package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.shell.ShellCommand

// Builds block mode's iptables and ip6tables commands as argument vectors.
// All rules live in HH_NAT and HH_FWD so one flush and delete undoes everything.
object IptablesRuleBuilder {
    const val NAT_CHAIN = "HH_NAT"
    const val FILTER_CHAIN = "HH_FWD"
    const val RULE_COMMENT_PREFIX = "hh-rule-"
    private const val DOH_COMMENT = "hh-doh"

    private enum class Family(val binary: String) { V4("iptables"), V6("ip6tables") }

    // Steps that create, fill and hook up both chains in both families. Safe to run repeatedly.
    // @param plan BlockPlan - validated inputs
    fun apply(plan: BlockPlan): RuleSet {
        val main = buildList {
            addAll(filterSteps(Family.V4, plan))
            addAll(natSteps(Family.V4, plan))
            addAll(filterSteps(Family.V6, plan))
        }
        return RuleSet(
            main = main,
            v6Nat = natSteps(Family.V6, plan),
            v6NatFallback = Transport.entries.map { proto ->
                NetfilterStep.Run(cmd(Family.V6, "filter", "-A", FILTER_CHAIN, "-p", proto.arg, "--dport", "53", "-j", "DROP"))
            },
        )
    }

    // Steps that remove jumps and chains in both families. Every step may fail harmlessly.
    // @param iface InterfaceName - interface the jumps were added for
    fun teardown(iface: InterfaceName): List<NetfilterStep> = Family.entries.flatMap { family ->
        listOf(
            NetfilterStep.RepeatUntilFail(cmd(family, "nat", "-D", "PREROUTING", "-i", iface.value, "-j", NAT_CHAIN)),
            NetfilterStep.RepeatUntilFail(cmd(family, "filter", "-D", "FORWARD", "-i", iface.value, "-j", FILTER_CHAIN)),
            NetfilterStep.Run(cmd(family, "nat", "-F", NAT_CHAIN), mayFail = true),
            NetfilterStep.Run(cmd(family, "nat", "-X", NAT_CHAIN), mayFail = true),
            NetfilterStep.Run(cmd(family, "filter", "-F", FILTER_CHAIN), mayFail = true),
            NetfilterStep.Run(cmd(family, "filter", "-X", FILTER_CHAIN), mayFail = true),
        )
    }

    // Lists HH_FWD with exact counters, for rule hit counts.
    fun listCounters(): List<ShellCommand> = Family.entries.map { cmd(it, "filter", "-L", FILTER_CHAIN, "-v", "-n", "-x") }

    private fun natSteps(family: Family, plan: BlockPlan): List<NetfilterStep> = buildList {
        add(NetfilterStep.Run(cmd(family, "nat", "-N", NAT_CHAIN), mayFail = true))
        add(NetfilterStep.Run(cmd(family, "nat", "-F", NAT_CHAIN)))
        Transport.entries.forEach { proto ->
            add(
                NetfilterStep.Run(
                    cmd(
                        family,
                        "nat",
                        "-A",
                        NAT_CHAIN,
                        "-p",
                        proto.arg,
                        "--dport",
                        "53",
                        "-j",
                        "REDIRECT",
                        "--to-ports",
                        "${plan.resolverPort}",
                    ),
                ),
            )
        }
        add(jump(family, "nat", "PREROUTING", plan.iface, NAT_CHAIN))
    }

    private fun filterSteps(family: Family, plan: BlockPlan): List<NetfilterStep> = buildList {
        add(NetfilterStep.Run(cmd(family, "filter", "-N", FILTER_CHAIN), mayFail = true))
        add(NetfilterStep.Run(cmd(family, "filter", "-F", FILTER_CHAIN)))
        // QUIC falls back to TCP, where SNI and HTTP are visible.
        add(NetfilterStep.Run(cmd(family, "filter", "-A", FILTER_CHAIN, "-p", "udp", "--dport", "443", "-j", "DROP")))
        // DNS over TLS and DNS over QUIC would bypass the resolver.
        Transport.entries.forEach { proto ->
            add(NetfilterStep.Run(cmd(family, "filter", "-A", FILTER_CHAIN, "-p", proto.arg, "--dport", "853", "-j", "DROP")))
        }
        plan.dohProviders.filter { family.matches(it) }.forEach { ip ->
            add(
                NetfilterStep.Run(
                    cmd(
                        family,
                        "filter",
                        "-A",
                        FILTER_CHAIN,
                        "-d",
                        ip.toCanonicalString(),
                        "-m",
                        "comment",
                        "--comment",
                        DOH_COMMENT,
                        "-j",
                        "DROP",
                    ),
                ),
            )
        }
        plan.hostRules.filter { family.matches(it.target.network) }.forEach { rule -> add(NetfilterStep.Run(hostRule(family, rule))) }
        plan.deviceRules.forEach { rule -> add(deviceRule(family, rule)) }
        add(jump(family, "filter", "FORWARD", plan.iface, FILTER_CHAIN))
    }

    private fun hostRule(family: Family, rule: ValidatedRule.Host): ShellCommand {
        val args = mutableListOf("-A", FILTER_CHAIN)
        rule.scope?.let { args += listOf("-s", it.toCanonicalString()) }
        args += listOf("-d", rule.target.toString(), "-m", "comment", "--comment", "$RULE_COMMENT_PREFIX${rule.id}", "-j", "DROP")
        return cmd(family, "filter", args)
    }

    // MAC first; the device's IP only when the kernel has no MAC match and the IP is in this family.
    private fun deviceRule(family: Family, rule: ValidatedRule.Device): NetfilterStep {
        val comment = listOf("-m", "comment", "--comment", "$RULE_COMMENT_PREFIX${rule.id}", "-j", "DROP")
        val byMac = cmd(family, "filter", listOf("-A", FILTER_CHAIN, "-m", "mac", "--mac-source", rule.mac) + comment)
        val byIp = rule.fallbackIp?.takeIf { family.matches(it) }?.let { ip ->
            cmd(family, "filter", listOf("-A", FILTER_CHAIN, "-s", ip.toCanonicalString()) + comment)
        }
        return NetfilterStep.Fallback(byMac, byIp)
    }

    private fun jump(family: Family, table: String, parent: String, iface: InterfaceName, chain: String) = NetfilterStep.EnsureJump(
        check = cmd(family, table, "-C", parent, "-i", iface.value, "-j", chain),
        command = cmd(family, table, "-I", parent, "1", "-i", iface.value, "-j", chain),
    )

    // -w waits for the xtables lock instead of failing when netd holds it.
    private fun cmd(family: Family, table: String, vararg args: String) = cmd(family, table, args.asList())

    private fun cmd(family: Family, table: String, args: List<String>) = ShellCommand(listOf(family.binary, "-w", "-t", table) + args)

    private fun Family.matches(address: IpAddress) = (this == Family.V4) == (address is IpAddress.V4)

    private enum class Transport(val arg: String) { UDP("udp"), TCP("tcp") }
}
