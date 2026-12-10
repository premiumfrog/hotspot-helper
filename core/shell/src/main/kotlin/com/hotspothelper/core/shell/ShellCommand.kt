package com.hotspothelper.core.shell

// One shell command as an argument vector, rendered with each argument quoted unless plainly safe.
// Values are validated before they get here; quoting is a second, independent guard against injection.
// @param argv List<String> - program and arguments
// @param background Boolean - detach from the shell (stdio to /dev/null, run with &)
data class ShellCommand(val argv: List<String>, val background: Boolean = false) {
    init {
        require(argv.isNotEmpty()) { "empty command" }
        require(argv.none { it.contains('\u0000') }) { "NUL in argument" }
    }

    // POSIX sh text for this command.
    fun render(): String {
        val text = argv.joinToString(" ") { ShellQuoting.quote(it) }
        return if (background) "$text </dev/null >/dev/null 2>&1 &" else text
    }

    override fun toString(): String = render()

    companion object {
        fun of(vararg argv: String): ShellCommand = ShellCommand(argv.toList())
    }
}

// POSIX single-quote quoting.
object ShellQuoting {
    private val SAFE = Regex("[A-Za-z0-9_./:=@%+,-]+")

    // Leaves plainly safe words bare for readable logs and golden tests; quotes everything else.
    // @param arg String - one argument
    fun quote(arg: String): String = when {
        arg.isEmpty() -> "''"
        SAFE.matches(arg) -> arg
        else -> "'" + arg.replace("'", "'\\''") + "'"
    }
}

// Exit code and output lines of one command.
data class CommandResult(val exitCode: Int, val stdout: List<String>, val stderr: List<String>) {
    val isSuccess: Boolean get() = exitCode == 0
}

// The single path by which the app runs privileged shell commands.
// Rule builders and services produce ShellCommand values; only implementations of this execute them.
interface CommandRunner {
    // Runs the command in the privileged shell and waits for it.
    // @param command ShellCommand - command to run
    suspend fun run(command: ShellCommand): CommandResult

    // True when a privileged shell can be obtained.
    suspend fun isPrivileged(): Boolean
}
