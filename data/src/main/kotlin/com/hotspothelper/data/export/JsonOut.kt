package com.hotspothelper.data.export

import java.io.Writer
import java.util.Locale

// Minimal streaming JSON writer for exports, so the format does not depend on android.util.JsonWriter
// and can be tested on the JVM. Callers keep structure balanced; strings are always escaped.
class JsonOut(private val out: Writer) {
    private val needsComma = ArrayDeque<Boolean>()
    private var afterName = false

    fun beginObject(): JsonOut = open('{')

    fun endObject(): JsonOut = close('}')

    fun beginArray(): JsonOut = open('[')

    fun endArray(): JsonOut = close(']')

    fun name(name: String): JsonOut {
        separator()
        string(name)
        out.write(":")
        afterName = true
        return this
    }

    fun value(value: String?): JsonOut = raw { if (value == null) out.write("null") else string(value) }

    fun value(value: Long?): JsonOut = raw { out.write(value?.toString() ?: "null") }

    fun value(value: Boolean): JsonOut = raw { out.write(value.toString()) }

    fun strings(values: List<String>): JsonOut {
        beginArray()
        values.forEach { value(it) }
        return endArray()
    }

    private fun open(ch: Char): JsonOut {
        separator()
        out.write(ch.code)
        markWritten()
        needsComma.addLast(false)
        return this
    }

    private fun close(ch: Char): JsonOut {
        needsComma.removeLast()
        out.write(ch.code)
        markWritten()
        return this
    }

    private inline fun raw(block: () -> Unit): JsonOut {
        separator()
        block()
        markWritten()
        return this
    }

    private fun separator() {
        if (afterName) return
        if (needsComma.lastOrNull() == true) out.write(",")
    }

    private fun markWritten() {
        afterName = false
        if (needsComma.isNotEmpty()) needsComma[needsComma.lastIndex] = true
    }

    private fun string(text: String) {
        out.write("\"")
        text.forEach { ch ->
            when {
                ch == '"' -> out.write("\\\"")
                ch == '\\' -> out.write("\\\\")
                ch == '\n' -> out.write("\\n")
                ch == '\r' -> out.write("\\r")
                ch == '\t' -> out.write("\\t")
                ch < ' ' || ch == '\u2028' || ch == '\u2029' -> out.write(String.format(Locale.ROOT, "\\u%04x", ch.code))
                else -> out.write(ch.code)
            }
        }
        out.write("\"")
    }
}
