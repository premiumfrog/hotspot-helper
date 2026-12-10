package com.hotspothelper.core.model.net

// A validated, lower-cased DNS name used in block rules.
// Rules come from user input and imported hosts files, so every label is checked.
@JvmInline
value class DomainName private constructor(val value: String) {
    val labels: List<String> get() = value.split('.')

    // True when this name equals the other or is a subdomain of it.
    // @param suffix DomainName - parent domain
    fun isSameOrSubdomainOf(suffix: DomainName): Boolean =
        value == suffix.value || value.endsWith(".${suffix.value}")

    override fun toString(): String = value

    companion object {
        private val LABEL = Regex("[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")
        private const val MAX_LENGTH = 253

        // Returns a normalised name, or null when the text is not a valid DNS name.
        // A single trailing dot is accepted; wildcards and IP literals are rejected.
        // @param raw String - candidate name
        fun parse(raw: String?): DomainName? {
            val text = raw?.trim()?.lowercase()?.removeSuffix(".") ?: return null
            if (text.isEmpty() || text.length > MAX_LENGTH) return null
            val labels = text.split('.')
            if (labels.any { !LABEL.matches(it) }) return null
            if (IpAddress.parse(text) != null) return null
            if (labels.last().all(Char::isDigit)) return null
            return DomainName(text)
        }
    }
}
