package com.hotspothelper.blocking

import com.hotspothelper.core.shell.CommandResult
import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.ShellCommand

// In-memory iptables/ip6tables that interprets the subset of commands block mode uses.
// Lets tests check idempotency and teardown against state rather than command text.
class FakeNetfilter(private val ipv6NatSupported: Boolean = true) : CommandRunner {
    // (binary, table) -> chain -> rule specs
    val tables = mutableMapOf<Pair<String, String>, MutableMap<String, MutableList<String>>>()
    val log = mutableListOf<String>()

    init {
        listOf("iptables", "ip6tables").forEach { bin ->
            tables[bin to "nat"] = mutableMapOf("PREROUTING" to mutableListOf("-j oem_nat_pre"), "POSTROUTING" to mutableListOf())
            tables[bin to "filter"] =
                mutableMapOf("FORWARD" to mutableListOf("-j oem_fwd", "-j tetherctrl_FORWARD"), "INPUT" to mutableListOf())
        }
    }

    fun chain(bin: String, table: String, chain: String): List<String>? = tables[bin to table]?.get(chain)

    override suspend fun isPrivileged() = true

    override suspend fun run(command: ShellCommand): CommandResult {
        log += command.render()
        val argv = command.argv
        val bin = argv[0]
        if (bin !in setOf("iptables", "ip6tables") || argv[1] != "-w" || argv[2] != "-t") return fail("unsupported")
        val table = argv[3]
        if (bin == "ip6tables" && table == "nat" && !ipv6NatSupported) return fail("can't initialize ip6tables table `nat'")
        val chains = tables[bin to table] ?: return fail("no table")
        return apply(chains, op = argv[4], name = argv[5], rest = argv.drop(6))
    }

    private fun apply(chains: MutableMap<String, MutableList<String>>, op: String, name: String, rest: List<String>): CommandResult {
        val spec = rest.joinToString(" ")
        return when (op) {
            "-N" -> if (chains.containsKey(name)) fail("Chain already exists.") else ok { chains[name] = mutableListOf() }
            "-F" -> chains[name]?.let { rules -> ok { rules.clear() } } ?: fail("No chain")
            "-X" -> deleteChain(chains, name)
            "-A" -> chains[name]?.let { rules -> target(chains, rest) ?: ok { rules += spec } } ?: fail("No chain")
            "-I" -> insert(chains, name, rest)
            else -> lookup(chains, op, name, spec)
        }
    }

    private fun lookup(chains: MutableMap<String, MutableList<String>>, op: String, name: String, spec: String): CommandResult =
        when (op) {
            "-C" -> if (chains[name]?.contains(spec) == true) ok {} else fail("Bad rule")
            "-D" -> if (chains[name]?.remove(spec) == true) ok {} else fail("Bad rule")
            "-L" -> ok {}
            else -> fail("unknown op $op")
        }

    private fun deleteChain(chains: MutableMap<String, MutableList<String>>, name: String): CommandResult {
        val rules = chains[name]
        return when {
            rules == null -> fail("No chain")
            rules.isNotEmpty() -> fail("Directory not empty")
            chains.values.any { chain -> chain.any { it.endsWith("-j $name") } } -> fail("Too many links")
            else -> ok { chains.remove(name) }
        }
    }

    private fun insert(chains: Map<String, MutableList<String>>, name: String, rest: List<String>): CommandResult {
        val rules = chains[name] ?: return fail("No chain")
        val spec = rest.drop(1)
        return target(chains, spec) ?: ok { rules.add(rest.first().toInt() - 1, spec.joinToString(" ")) }
    }

    // A -j to a user chain that does not exist fails, as in iptables.
    private fun target(chains: Map<String, List<String>>, spec: List<String>): CommandResult? {
        val jump = spec.indexOf("-j").takeIf { it >= 0 }?.let { spec.getOrNull(it + 1) } ?: return null
        return if (jump.startsWith("HH_") && !chains.containsKey(jump)) fail("Couldn't load target") else null
    }

    private inline fun ok(block: () -> Unit): CommandResult {
        block()
        return CommandResult(0, emptyList(), emptyList())
    }

    private fun fail(message: String) = CommandResult(1, emptyList(), listOf(message))
}
