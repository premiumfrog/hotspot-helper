package com.hotspothelper.blocking.netfilter

import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.shell.ShellCommand
import com.hotspothelper.core.shell.ShellQuoting

// Renders the teardown as a standalone sh script for the watchdog, boot cleanup and startup reconcile.
// It is written when block mode starts, so it carries the interface and the saved offload value with it.
object TeardownScript {
    const val MAX_REPEATS = 32

    // @param iface InterfaceName - interface the jumps were added for
    // @param tcpdumpPidFile String - pidfile of the running tcpdump
    // @param markerFile String - rulesApplied marker removed as the last step
    // @param savedOffload OffloadValue? - value to restore; null leaves the setting alone
    fun render(iface: InterfaceName, tcpdumpPidFile: String, markerFile: String, savedOffload: OffloadValue?): String = buildString {
        appendLine("#!/system/bin/sh")
        appendLine("# Hotspot Helper block-mode teardown. Safe to run more than once.")
        appendLine("set -f")
        appendLine("repeat_until_fail() { n=0; while [ \"\$n\" -lt $MAX_REPEATS ] && \"\$@\" >/dev/null 2>&1; do n=\$((n+1)); done; }")
        IptablesRuleBuilder.teardown(iface).forEach { step ->
            when (step) {
                is NetfilterStep.RepeatUntilFail -> appendLine("repeat_until_fail ${step.command.render()}")
                else -> appendLine("${step.command.render()} >/dev/null 2>&1")
            }
        }
        val pid = ShellQuoting.quote(tcpdumpPidFile)
        // Kill only a numeric pid whose command line is still our tcpdump, so a reused pid is never hit.
        appendLine("if [ -f $pid ]; then")
        appendLine("  p=\$(cat $pid)")
        appendLine("  case \"\$p\" in")
        appendLine("    ''|*[!0-9]*) ;;")
        appendLine("    *) grep -qF libtcpdump \"/proc/\$p/cmdline\" 2>/dev/null && kill \"\$p\" 2>/dev/null ;;")
        appendLine("  esac")
        appendLine("  rm -f $pid")
        appendLine("fi")
        savedOffload?.let { appendLine("${OffloadSetting.restoreCommand(it).render()} >/dev/null 2>&1") }
        appendLine("rm -f ${ShellQuoting.quote(markerFile)}")
    }

    // Command that runs a written script with the system shell.
    fun runCommand(scriptPath: String): ShellCommand = ShellCommand.of("sh", scriptPath)
}

// A detached shell that runs the teardown script if the app process dies while block mode is on.
object Watchdog {
    // The loop also checks /proc/<pid>/cmdline so a recycled pid cannot keep it alive forever.
    private const val LOOP = "echo \$\$ > \"\$4\"; " +
        "while kill -0 \"\$1\" 2>/dev/null && grep -qF \"\$2\" \"/proc/\$1/cmdline\" 2>/dev/null; do sleep 2; done; " +
        "rm -f \"\$4\"; sh \"\$3\""

    // @param appPid Int - app process id
    // @param packageName String - expected command line of that process
    // @param scriptPath String - teardown script
    // @param pidFile String - where the watchdog records its own pid
    fun command(appPid: Int, packageName: String, scriptPath: String, pidFile: String): ShellCommand {
        require(appPid > 0) { "bad pid" }
        require(PACKAGE.matches(packageName)) { "bad package name" }
        // Values travel as positional parameters, never inside the script text.
        return ShellCommand(
            listOf("setsid", "sh", "-c", LOOP, "hh-watchdog", appPid.toString(), packageName, scriptPath, pidFile),
            background = true,
        )
    }

    // Kills a running watchdog by its pidfile, before a normal teardown.
    fun stopCommand(pidFile: String): ShellCommand = ShellCommand(
        listOf(
            "sh",
            "-c",
            "[ -f \"\$0\" ] && p=\$(cat \"\$0\") && case \"\$p\" in ''|*[!0-9]*) ;; *) kill \"\$p\" 2>/dev/null ;; esac; rm -f \"\$0\"",
            pidFile,
        ),
    )

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
}
