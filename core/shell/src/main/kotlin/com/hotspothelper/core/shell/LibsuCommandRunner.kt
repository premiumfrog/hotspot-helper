package com.hotspothelper.core.shell

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

// CommandRunner backed by libsu's shared root shell.
// libsu keeps one shell process, so commands are serialised and cheap to run.
@Singleton
class LibsuCommandRunner internal constructor(private val io: CoroutineDispatcher) : CommandRunner {
    @Inject constructor() : this(Dispatchers.IO)

    override suspend fun run(command: ShellCommand): CommandResult = withContext(io) {
        val shell = Shell.getShell()
        if (!shell.isRoot) return@withContext CommandResult(NOT_PRIVILEGED, emptyList(), listOf("privileged shell unavailable"))
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        val result = shell.newJob().add(command.render()).to(out, err).exec()
        CommandResult(result.code, out, err)
    }

    override suspend fun isPrivileged(): Boolean = withContext(io) {
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
    }

    companion object {
        const val NOT_PRIVILEGED = 126

        // Configures libsu before the first shell is created; call once from Application.onCreate.
        fun configureDefaults() {
            Shell.enableVerboseLogging = false
            Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(SHELL_START_TIMEOUT_SECONDS))
        }

        private const val SHELL_START_TIMEOUT_SECONDS = 15L
    }
}
