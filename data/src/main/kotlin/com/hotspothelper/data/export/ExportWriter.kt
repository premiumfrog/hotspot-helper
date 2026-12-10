package com.hotspothelper.data.export

import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.TlsEvent
import java.io.File
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Session facts written at the top of events.json.
data class ExportSession(
    val id: Long,
    val name: String?,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val iface: String,
    val subnet: String,
    val mode: String,
)

// Everything one export zip holds.
data class ExportContent(
    val session: ExportSession,
    val pcaps: List<File>,
    val dns: List<DnsEvent>,
    val http: List<HttpEvent>,
    val tls: List<TlsEvent>,
)

// Writes a session export: the pcap files, events.json and dns.csv, in one zip stream.
// Pure JVM so the format is unit tested; Android code only supplies the OutputStream.
object ExportWriter {
    // @param out OutputStream - destination; closed by the caller
    // @param content ExportContent - what to write
    fun write(out: OutputStream, content: ExportContent) {
        val zip = ZipOutputStream(out)
        content.pcaps.forEach { file ->
            zip.putNextEntry(ZipEntry("pcap/${file.name}"))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry("events.json"))
        writeJson(zip, content)
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("dns.csv"))
        writeDnsCsv(zip, content.dns)
        zip.closeEntry()
        zip.finish()
    }

    // Zip file name for a session, safe for any file system.
    fun fileName(session: ExportSession): String {
        val stamp = Instant.ofEpochMilli(session.startedAtMillis).toString().replace(":", "").substringBefore('.')
        return "hotspot-helper-session-${session.id}-$stamp.zip"
    }

    private fun writeJson(out: OutputStream, content: ExportContent) {
        val writer = OutputStreamWriter(NonClosing(out), Charsets.UTF_8).buffered()
        val json = JsonOut(writer)
        val s = content.session
        json.beginObject()
        json.name("session").beginObject()
            .name("id").value(s.id)
            .name("name").value(s.name)
            .name("startedAt").value(iso(s.startedAtMillis * MICROS_PER_MILLI))
            .name("endedAt").value(s.endedAtMillis?.let { iso(it * MICROS_PER_MILLI) })
            .name("interface").value(s.iface)
            .name("subnet").value(s.subnet)
            .name("mode").value(s.mode)
            .endObject()
        json.name("dns").beginArray()
        content.dns.forEach { e ->
            json.beginObject()
                .name("time").value(iso(e.tsMicros)).name("client").value(e.clientIp).name("server").value(e.serverIp)
                .name("transport").value(e.transport.name).name("name").value(e.qname).name("type").value(DnsTypes.name(e.qtype))
                .name("rcode").value(e.rcode?.let(DnsTypes::rcodeName)).name("answers").strings(e.answers)
                .name("latencyMs").value(e.latencyMs).name("blocked").value(e.blocked)
            ref(json, e.ref?.pcapFile, e.ref?.byteOffset).endObject()
        }
        json.endArray()
        json.name("http").beginArray()
        content.http.forEach { e ->
            json.beginObject()
                .name("time").value(iso(e.tsMicros)).name("client").value(e.clientIp).name("server").value(e.serverIp)
                .name("port").value(e.port.toLong()).name("method").value(e.method).name("host").value(e.host).name("path").value(e.path)
                .name("status").value(e.status?.toLong()).name("contentType").value(e.contentType)
                .name("requestHeaders").strings(e.reqHeaders.map { "${it.name}: ${it.value}" })
                .name("responseHeaders").strings(e.respHeaders.map { "${it.name}: ${it.value}" })
                .name("bodyPreview").value(e.bodyPreview)
            ref(json, e.ref?.pcapFile, e.ref?.byteOffset).endObject()
        }
        json.endArray()
        json.name("tls").beginArray()
        content.tls.forEach { e ->
            json.beginObject()
                .name("time").value(iso(e.tsMicros)).name("client").value(e.clientIp).name("server").value(e.serverIp)
                .name(
                    "port",
                ).value(e.port.toLong()).name("sni").value(e.sni).name("alpn").strings(e.alpn).name("version").value(e.tlsVersion)
            ref(json, e.ref?.pcapFile, e.ref?.byteOffset).endObject()
        }
        json.endArray()
        json.endObject()
        writer.flush()
    }

    private fun ref(json: JsonOut, file: String?, offset: Long?): JsonOut =
        json.name("pcapFile").value(file).name("byteOffset").value(offset)

    private fun writeDnsCsv(out: OutputStream, events: List<DnsEvent>) {
        val writer = OutputStreamWriter(NonClosing(out), Charsets.UTF_8).buffered()
        writer.write("time,client,server,name,type,rcode,answers,latency_ms,blocked\r\n")
        events.forEach { e ->
            val cells = listOf(
                iso(e.tsMicros),
                e.clientIp,
                e.serverIp,
                e.qname,
                DnsTypes.name(e.qtype),
                e.rcode?.let(DnsTypes::rcodeName).orEmpty(),
                e.answers.joinToString(" "),
                e.latencyMs?.toString().orEmpty(),
                e.blocked.toString(),
            )
            writer.write(cells.joinToString(",") { csv(it) })
            writer.write("\r\n")
        }
        writer.flush()
    }

    // Quotes per RFC 4180 and defuses spreadsheet formulas: names come from the network and are untrusted.
    internal fun csv(cell: String): String {
        val safe = if (cell.isNotEmpty() && cell[0] in FORMULA_START) "'$cell" else cell
        return if (safe.any { it in CSV_SPECIAL }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    private fun iso(micros: Long): String =
        Instant.ofEpochSecond(micros / MICROS_PER_SECOND, (micros % MICROS_PER_SECOND) * NANOS_PER_MICRO).toString()

    private val FORMULA_START = setOf('=', '+', '-', '@', '\t', '\r')
    private val CSV_SPECIAL = setOf(',', '"', '\n', '\r')
    private const val MICROS_PER_SECOND = 1_000_000L
    private const val MICROS_PER_MILLI = 1_000L
    private const val NANOS_PER_MICRO = 1_000L

    // The zip stream must stay open between entries.
    private class NonClosing(private val delegate: OutputStream) : OutputStream() {
        override fun write(b: Int) = delegate.write(b)

        override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)

        override fun flush() = delegate.flush()

        override fun close() = flush()
    }
}
