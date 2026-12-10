package com.hotspothelper.core.shell

import com.hotspothelper.core.model.net.InterfaceName
import java.io.File

// Builds and re-checks tcpdump's argument vector.
// The privileged process accepts only vectors that pass check(), so a compromised caller cannot run arbitrary programs.
object TcpdumpArguments {
    const val LIBRARY_NAME = "libtcpdump.so"
    const val MIN_SNAPLEN = 64
    const val MAX_SNAPLEN = 262_144
    private const val ARGUMENT_COUNT = 9

    // @param binary File - verified libtcpdump.so
    // @param iface InterfaceName - capture interface
    // @param snaplen Int - bytes kept per packet
    fun build(binary: File, iface: InterfaceName, snaplen: Int): List<String> {
        require(snaplen in MIN_SNAPLEN..MAX_SNAPLEN) { "snaplen $snaplen out of range" }
        return listOf(binary.path, "-i", iface.value, "-n", "-U", "-s", snaplen.toString(), "-w", "-")
    }

    // Validates a vector received over binder; returns null when it is acceptable, otherwise the reason.
    fun check(argv: List<String>): String? {
        if (argv.size != ARGUMENT_COUNT) return "unexpected argument count"
        val binary = File(argv[0])
        val snaplen = argv[6].toIntOrNull()
        return when {
            binary.name != LIBRARY_NAME || !binary.isAbsolute || argv[0].contains("..") -> "not the bundled tcpdump"
            argv[1] != "-i" || InterfaceName.parse(argv[2])?.value != argv[2] -> "bad interface"
            argv.subList(3, 5) != listOf("-n", "-U") || argv[5] != "-s" -> "unexpected flags"
            snaplen == null || snaplen !in MIN_SNAPLEN..MAX_SNAPLEN -> "bad snaplen"
            argv.subList(7, 9) != listOf("-w", "-") -> "unexpected output"
            else -> null
        }
    }

    // A pidfile must live in the app's run directory and be a plain name.
    fun checkPidFile(path: String): Boolean {
        val file = File(path)
        return file.isAbsolute && !path.contains("..") && file.name == "tcpdump.pid" && file.parentFile?.name == "run"
    }
}
