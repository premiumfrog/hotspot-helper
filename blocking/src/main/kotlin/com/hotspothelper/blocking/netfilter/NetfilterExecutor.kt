package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.ShellCommand

// A required rule failed; carries the command and stderr for the Error state.
class NetfilterException(val command: ShellCommand, val stderr: String) : Exception("${command.argv.take(4).joinToString(" ")}: $stderr")

// What apply managed to set up.
// @param ipv6DnsRedirected Boolean - false when the kernel lacks IPv6 NAT and IPv6 DNS is dropped instead
data class ApplyReport(val ipv6DnsRedirected: Boolean)

// Runs netfilter step lists through the single CommandRunner.
class NetfilterExecutor(private val runner: CommandRunner) {
    // Applies a rule set; throws NetfilterException on the first required failure.
    suspend fun apply(set: RuleSet): ApplyReport {
        set.main.forEach { runStrict(it) }
        val v6Ok = runCatching { set.v6Nat.forEach { runStrict(it) } }.isSuccess
        if (!v6Ok) set.v6NatFallback.forEach { runStrict(it) }
        return ApplyReport(ipv6DnsRedirected = v6Ok)
    }

    // Runs teardown steps; failures are expected (rules already gone) and ignored.
    suspend fun teardown(steps: List<NetfilterStep>) {
        steps.forEach { step ->
            when (step) {
                is NetfilterStep.RepeatUntilFail -> {
                    var n = 0
                    while (n < TeardownScript.MAX_REPEATS && runner.run(step.command).isSuccess) n++
                }
                else -> runner.run(step.command)
            }
        }
    }

    private suspend fun runStrict(step: NetfilterStep) {
        when (step) {
            is NetfilterStep.Run -> {
                val result = runner.run(step.command)
                if (!result.isSuccess && !step.mayFail) throw NetfilterException(step.command, result.stderr.joinToString(" "))
            }
            is NetfilterStep.EnsureJump -> {
                if (runner.run(step.check).isSuccess) return
                val result = runner.run(step.command)
                if (!result.isSuccess) throw NetfilterException(step.command, result.stderr.joinToString(" "))
            }
            is NetfilterStep.Fallback -> {
                if (runner.run(step.command).isSuccess) return
                val fallback = step.fallback ?: return
                val result = runner.run(fallback)
                if (!result.isSuccess) throw NetfilterException(fallback, result.stderr.joinToString(" "))
            }
            is NetfilterStep.RepeatUntilFail -> error("not an apply step")
        }
    }
}

// Reads per-rule packet counts from `iptables -L HH_FWD -v -n -x` output.
object RuleCounterParser {
    private val LINE = Regex("^\\s*(\\d+)\\s+\\d+\\s.*/\\* ${IptablesRuleBuilder.RULE_COMMENT_PREFIX}(\\d+) \\*/.*$")

    // @param outputs List<List<String>> - one listing per family
    fun parse(outputs: List<List<String>>): Map<Long, Long> {
        val hits = HashMap<Long, Long>()
        outputs.flatten().forEach { line ->
            val match = LINE.matchEntire(line) ?: return@forEach
            val packets = match.groupValues[1].toLongOrNull() ?: return@forEach
            val id = match.groupValues[2].toLongOrNull() ?: return@forEach
            hits[id] = (hits[id] ?: 0L) + packets
        }
        return hits
    }
}
