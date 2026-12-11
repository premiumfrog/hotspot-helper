package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.shell.ShellCommand

// Everything block mode needs to build its netfilter rules. Every field is already validated.
// @param iface InterfaceName - hotspot interface
// @param resolverPort Int - port of the in-app DNS resolver
// @param hostRules List<ValidatedRule.Host> - enabled IP/CIDR rules
// @param dohProviders List<IpAddress> - DNS-over-HTTPS endpoints to drop
// @param deviceRules List<ValidatedRule.Device> - devices cut off entirely
data class BlockPlan(
    val iface: InterfaceName,
    val resolverPort: Int = DEFAULT_RESOLVER_PORT,
    val hostRules: List<ValidatedRule.Host> = emptyList(),
    val deviceRules: List<ValidatedRule.Device> = emptyList(),
    val dohProviders: List<IpAddress> = DohProviders.addresses,
) {
    init {
        require(resolverPort in 1024..65535) { "resolver port must be unprivileged" }
    }

    companion object {
        const val DEFAULT_RESOLVER_PORT = 5353
    }
}

// One command in an apply sequence.
sealed interface NetfilterStep {
    val command: ShellCommand

    // Must succeed unless mayFail (e.g. -N on a chain that already exists).
    data class Run(override val command: ShellCommand, val mayFail: Boolean = false) : NetfilterStep

    // Inserts the jump only when `check` (the same rule with -C) reports it missing.
    data class EnsureJump(val check: ShellCommand, override val command: ShellCommand) : NetfilterStep

    // Runs `command`; when it fails (e.g. the kernel lacks the MAC match) runs `fallback`, which must succeed.
    // With no fallback the rule is skipped, so one unsupported device rule never stops block mode.
    data class Fallback(override val command: ShellCommand, val fallback: ShellCommand?) : NetfilterStep

    // Repeats until the command fails, bounded, to remove every copy of a rule.
    data class RepeatUntilFail(override val command: ShellCommand) : NetfilterStep
}

// The full apply sequence, split so IPv6 NAT can fall back when the kernel lacks it.
// @param main List<NetfilterStep> - IPv4 rules and the IPv6 filter rules
// @param v6Nat List<NetfilterStep> - IPv6 DNS redirect; optional on some kernels
// @param v6NatFallback List<NetfilterStep> - drops IPv6 DNS instead when v6Nat fails
data class RuleSet(val main: List<NetfilterStep>, val v6Nat: List<NetfilterStep>, val v6NatFallback: List<NetfilterStep>)
