package com.hotspothelper.core.model.net

// A validated Linux network interface name, safe to place in a shell argument.
// Interface names come from broadcasts, `ip` output and user input, so they are untrusted.
@JvmInline
value class InterfaceName private constructor(val value: String) {
    override fun toString(): String = value

    companion object {
        private val PATTERN = Regex("[a-zA-Z0-9_.-]{1,15}")

        // Returns a validated name, or null when the text is not a legal interface name.
        // @param raw String - candidate interface name
        fun parse(raw: String?): InterfaceName? {
            val trimmed = raw?.trim() ?: return null
            if (!PATTERN.matches(trimmed) || trimmed == "." || trimmed == "..") return null
            return InterfaceName(trimmed)
        }
    }
}
