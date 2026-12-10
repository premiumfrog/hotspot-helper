package com.hotspothelper.capture

// Counters tcpdump prints on SIGUSR1 and at exit.
data class TcpdumpCounters(
    val captured: Long? = null,
    val receivedByFilter: Long? = null,
    val droppedByKernel: Long? = null,
    val droppedByInterface: Long? = null,
)

// Interprets tcpdump's stderr: statistics lines, the "listening on" banner, and error text.
// stderr is untrusted text from a child process, so lines are bounded and matched strictly.
class TcpdumpStderrParser {
    var counters: TcpdumpCounters = TcpdumpCounters()
        private set

    // True once tcpdump reported that it is listening.
    var listening: Boolean = false
        private set

    // Last line that looked like an error, for the Error state shown to the user.
    var lastError: String? = null
        private set

    // @param rawLine String - one stderr line
    // Returns true when the counters changed.
    fun accept(rawLine: String): Boolean {
        val line = rawLine.take(MAX_LINE).trim()
        if (line.isEmpty()) return false
        STAT.matchEntire(line)?.let { match ->
            val value = match.groupValues[1].toLongOrNull() ?: return false
            counters = when (match.groupValues[2]) {
                "captured" -> counters.copy(captured = value)
                "received by filter" -> counters.copy(receivedByFilter = value)
                "dropped by kernel" -> counters.copy(droppedByKernel = value)
                "dropped by interface" -> counters.copy(droppedByInterface = value)
                else -> return false
            }
            return true
        }
        when {
            line.startsWith("tcpdump: listening on") || line.startsWith("listening on") -> listening = true
            line.startsWith("tcpdump:") -> lastError = line.removePrefix("tcpdump:").trim()
        }
        return false
    }

    private companion object {
        const val MAX_LINE = 512
        val STAT = Regex("(\\d{1,19}) packets? (captured|received by filter|dropped by kernel|dropped by interface)")
    }
}
