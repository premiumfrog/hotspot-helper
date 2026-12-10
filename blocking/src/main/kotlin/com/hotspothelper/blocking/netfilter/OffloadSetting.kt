package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.shell.ShellCommand

// The saved value of `tether_offload_disabled`, so teardown restores exactly what was there.
sealed interface OffloadValue {
    data object Unset : OffloadValue

    data class Value(val raw: Int) : OffloadValue
}

// Commands and parsing for the global tether_offload_disabled setting.
// Offload (eBPF or hardware) can let established tethered flows skip netfilter, so block mode turns it off.
object OffloadSetting {
    const val KEY = "tether_offload_disabled"

    fun readCommand(): ShellCommand = ShellCommand.of("settings", "get", "global", KEY)

    fun disableCommand(): ShellCommand = ShellCommand.of("settings", "put", "global", KEY, "1")

    // @param saved OffloadValue - value read before block mode changed it
    fun restoreCommand(saved: OffloadValue): ShellCommand = when (saved) {
        OffloadValue.Unset -> ShellCommand.of("settings", "delete", "global", KEY)
        is OffloadValue.Value -> ShellCommand.of("settings", "put", "global", KEY, saved.raw.toString())
    }

    // `settings get` prints "null" for an unset key. Anything unexpected returns null (unknown).
    // @param stdout List<String> - command output
    fun parse(stdout: List<String>): OffloadValue? {
        val text = stdout.firstOrNull()?.trim() ?: return null
        if (text == "null") return OffloadValue.Unset
        val value = text.toIntOrNull() ?: return null
        return if (value in 0..MAX_VALUE) OffloadValue.Value(value) else null
    }

    private const val MAX_VALUE = 9
}
