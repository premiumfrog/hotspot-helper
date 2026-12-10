package com.hotspothelper.parser.analyzer

import com.hotspothelper.core.model.event.DnsEvent
import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.event.PacketRef
import com.hotspothelper.core.model.event.Transport
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.parser.dns.DnsMessage

// Joins DNS queries with responses by DNS id and 5-tuple and produces one event per lookup.
// Unanswered queries are reported after a timeout so nothing silently disappears.
internal class DnsTracker(
    private val config: AnalyzerConfig,
    private val nextId: () -> Long,
    private val onAddress: (IpAddress, String) -> Unit,
    private val maxPending: Int = 4_096,
    private val timeoutMicros: Long = 10_000_000,
) {
    private data class Key(val key: FlowKey, val id: Int)

    private class Pending(val tsMicros: Long, val qname: String, val qtype: Int, val ref: PacketRef?)

    private val pending = LinkedHashMap<Key, Pending>()

    // @param upstream Boolean - message travelled client to server
    fun onMessage(flow: FlowKey, upstream: Boolean, message: DnsMessage, tsMicros: Long, ref: PacketRef?): List<DnsEvent> {
        val question = message.questions.firstOrNull() ?: return emptyList()
        val key = Key(flow, message.id)
        if (!message.isResponse) {
            if (!upstream) return emptyList()
            val out = ArrayList<DnsEvent>(1)
            if (pending.size >= maxPending) {
                val eldest = pending.keys.first()
                pending.remove(eldest)?.let { out += unanswered(eldest, it) }
            }
            pending[key] = Pending(tsMicros, question.name, question.type, ref)
            return out
        }
        val query = pending.remove(key)
        message.answers.forEach { answer ->
            if (answer.type == DnsTypes.A || answer.type == DnsTypes.AAAA) {
                IpAddress.parse(answer.text)?.let { onAddress(it, query?.qname ?: question.name) }
            }
        }
        return listOf(
            DnsEvent(
                id = nextId(),
                sessionId = config.sessionId,
                tsMicros = query?.tsMicros ?: tsMicros,
                clientIp = flow.client.toCanonicalString(),
                serverIp = flow.server.toCanonicalString(),
                transport = flow.transport,
                qname = query?.qname ?: question.name,
                qtype = query?.qtype ?: question.type,
                rcode = message.rcode,
                answers = message.answers.map { it.text },
                latencyMs = query?.let { (tsMicros - it.tsMicros).coerceAtLeast(0) / 1000 },
                blocked = false,
                ref = query?.ref ?: ref,
            ),
        )
    }

    // Reports queries older than the timeout, or all of them when force is set.
    fun expire(nowMicros: Long, force: Boolean = false): List<DnsEvent> {
        val out = ArrayList<DnsEvent>()
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val (key, value) = iterator.next()
            if (force || nowMicros - value.tsMicros > timeoutMicros) {
                out += unanswered(key, value)
                iterator.remove()
            }
        }
        return out
    }

    private fun unanswered(key: Key, p: Pending) = DnsEvent(
        id = nextId(),
        sessionId = config.sessionId,
        tsMicros = p.tsMicros,
        clientIp = key.key.client.toCanonicalString(),
        serverIp = key.key.server.toCanonicalString(),
        transport = key.key.transport,
        qname = p.qname,
        qtype = p.qtype,
        rcode = null,
        answers = emptyList(),
        latencyMs = null,
        blocked = false,
        ref = p.ref,
    )

    companion object {
        fun transportOf(isTcp: Boolean) = if (isTcp) Transport.TCP else Transport.UDP
    }
}
