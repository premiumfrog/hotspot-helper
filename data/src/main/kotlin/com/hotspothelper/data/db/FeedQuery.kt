package com.hotspothelper.data.db

import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.event.HttpEvent
import com.hotspothelper.core.model.event.TlsEvent
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.event.toFeedItem

// Live feed filter from the chips and search box.
// @param sessionId Long? - null for all sessions
// @param types Set<EventType> - empty means all types
// @param clientIp String? - one client or all
// @param search String? - substring of name, host, path or SNI
data class FeedFilter(
    val sessionId: Long? = null,
    val types: Set<EventType> = emptySet(),
    val clientIp: String? = null,
    val search: String? = null,
)

// Builds the UNION ALL query behind the paged feed. User text only ever travels as bound arguments.
object FeedQuery {
    private const val MAX_SEARCH = 200

    // @param filter FeedFilter - current filter
    // Returns SQL and its bind arguments in order.
    fun build(filter: FeedFilter): Pair<String, List<Any>> {
        val parts = ArrayList<String>(3)
        val args = ArrayList<Any>()
        val wanted = filter.types.ifEmpty { EventType.entries.toSet() }
        val pattern = filter.search?.trim()?.take(MAX_SEARCH)?.takeIf { it.isNotEmpty() }?.let { "%${escapeLike(it)}%" }
        EventType.entries.filter { it in wanted }.forEach { type ->
            val (select, searchColumns) = selectFor(type)
            val where = ArrayList<String>()
            filter.sessionId?.let {
                where += "sessionId = ?"
                args += it
            }
            filter.clientIp?.let {
                where += "clientIp = ?"
                args += it
            }
            pattern?.let { p ->
                where += searchColumns.joinToString(" OR ", "(", ")") { "$it LIKE ? ESCAPE '\\'" }
                searchColumns.forEach { _ -> args += p }
            }
            parts += select + if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")
        }
        return parts.joinToString(" UNION ALL ") + " ORDER BY tsMicros DESC, id DESC" to args
    }

    // Turns a projected row back into the same FeedItem the live window shows.
    fun toFeedItem(row: FeedRow): FeedItem? = when (row.type) {
        EventType.DNS.name -> DnsEvent(
            id = row.id,
            sessionId = row.sessionId,
            tsMicros = row.tsMicros,
            clientIp = row.clientIp,
            serverIp = row.serverIp,
            transport = Transport.UDP,
            qname = row.text1.orEmpty(),
            qtype = row.num1?.toInt() ?: 0,
            rcode = row.num2?.toInt(),
            answers = TextCodec.decodeList(row.text2),
            latencyMs = null,
            blocked = row.blocked,
            ref = null,
        ).toFeedItem()
        EventType.HTTP.name -> HttpEvent(
            id = row.id,
            sessionId = row.sessionId,
            tsMicros = row.tsMicros,
            clientIp = row.clientIp,
            serverIp = row.serverIp,
            port = 0,
            method = row.text1.orEmpty(),
            host = row.text2,
            path = row.text3.orEmpty(),
            status = row.num1?.toInt(),
            reqHeaders = emptyList(),
            respHeaders = emptyList(),
            contentType = null,
            bodyPreview = null,
            ref = null,
        ).toFeedItem()
        EventType.TLS.name -> TlsEvent(
            id = row.id,
            sessionId = row.sessionId,
            tsMicros = row.tsMicros,
            clientIp = row.clientIp,
            serverIp = row.serverIp,
            port = row.num1?.toInt() ?: 0,
            sni = row.text1,
            alpn = TextCodec.decodeCsv(row.text2),
            tlsVersion = row.text3.orEmpty(),
            ref = null,
        ).toFeedItem()
        else -> null
    }

    private fun selectFor(type: EventType): Pair<String, List<String>> = when (type) {
        EventType.DNS ->
            "SELECT id, 'DNS' AS type, sessionId, tsMicros, clientIp, serverIp, qname AS text1, answers AS text2, NULL AS text3, " +
                "qtype AS num1, rcode AS num2, blocked FROM dns_event" to listOf("qname")
        EventType.HTTP ->
            "SELECT id, 'HTTP' AS type, sessionId, tsMicros, clientIp, serverIp, method AS text1, host AS text2, path AS text3, " +
                "status AS num1, NULL AS num2, 0 AS blocked FROM http_event" to listOf("host", "path")
        EventType.TLS ->
            "SELECT id, 'TLS' AS type, sessionId, tsMicros, clientIp, serverIp, sni AS text1, alpn AS text2, tlsVersion AS text3, " +
                "port AS num1, NULL AS num2, 0 AS blocked FROM tls_event" to listOf("sni", "serverIp")
    }

    private fun escapeLike(text: String): String = buildString {
        text.forEach { ch ->
            if (ch == '%' || ch == '_' || ch == '\\') append('\\')
            append(ch)
        }
    }
}
