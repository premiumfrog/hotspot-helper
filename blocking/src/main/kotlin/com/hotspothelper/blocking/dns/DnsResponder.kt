package com.hotspothelper.blocking.dns

import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.model.settings.BlockedResponse
import com.hotspothelper.parser.bytes.MalformedPacketException
import com.hotspothelper.parser.dns.DnsCodec
import com.hotspothelper.parser.dns.DnsEncoder
import com.hotspothelper.parser.dns.DnsMessage
import com.hotspothelper.parser.dns.DnsQuestion

// What to do with one client query.
sealed interface DnsDecision {
    // Answer locally with these bytes.
    class Respond(val bytes: ByteArray, val question: DnsQuestion?, val blockedBy: ValidatedRule.Domain?) : DnsDecision

    // Send the query upstream unchanged.
    data class Forward(val question: DnsQuestion?) : DnsDecision

    // Not a DNS query worth answering (garbage or a response); drop it.
    data object Ignore : DnsDecision
}

// Decides between a synthesized block answer and forwarding, and builds error replies.
// Pure: no sockets, so every client input case is unit tested.
object DnsResponder {
    private const val RCODE_FORMERR = 1
    private const val RCODE_SERVFAIL = 2
    private const val RCODE_NXDOMAIN = 3
    private const val HEADER_SIZE = 12
    private const val BLOCK_TTL = 60L

    // @param query ByteArray - client query, no TCP length prefix
    // @param client IpAddress - client address
    // @param matcher BlocklistMatcher - current rules
    // @param mode BlockedResponse - 0.0.0.0/:: or NXDOMAIN
    fun decide(query: ByteArray, client: IpAddress, matcher: BlocklistMatcher, mode: BlockedResponse): DnsDecision {
        val message = try {
            DnsCodec.decode(query)
        } catch (_: MalformedPacketException) {
            return if (query.size >= HEADER_SIZE && query[2].toInt() and 0x80 == 0) {
                DnsDecision.Respond(headerOnly(query, RCODE_FORMERR), null, null)
            } else {
                DnsDecision.Ignore
            }
        }
        if (message.isResponse) return DnsDecision.Ignore
        val question = message.questions.singleOrNull()
        if (message.opcode != 0 || question == null) return DnsDecision.Forward(question)
        val rule = matcher.match(question.name, client) ?: return DnsDecision.Forward(question)
        return DnsDecision.Respond(blockedAnswer(message, question, mode), question, rule)
    }

    // SERVFAIL for a query the upstream did not answer.
    fun servfail(query: ByteArray): ByteArray? = if (query.size >= HEADER_SIZE) errorReply(query, RCODE_SERVFAIL) else null

    private fun blockedAnswer(query: DnsMessage, question: DnsQuestion, mode: BlockedResponse): ByteArray {
        val sinkhole = when {
            mode == BlockedResponse.NXDOMAIN -> null
            question.type == DnsTypes.A -> IpAddress.V4(0)
            question.type == DnsTypes.AAAA -> IpAddress.V6(0, 0)
            else -> null
        }
        val rcode = if (mode == BlockedResponse.NXDOMAIN) RCODE_NXDOMAIN else 0
        val answers = sinkhole?.let {
            listOf(DnsEncoder.Answer(question.name, question.type, BLOCK_TTL, DnsEncoder.addressRdata(it)))
        }.orEmpty()
        return runCatching { DnsEncoder.encode(query.id, DnsEncoder.responseFlags(query, rcode), listOf(question), answers) }
            .getOrElse { DnsEncoder.encode(query.id, DnsEncoder.responseFlags(query, rcode), emptyList()) }
    }

    private fun errorReply(query: ByteArray, rcode: Int): ByteArray {
        val message = runCatching { DnsCodec.decode(query) }.getOrNull()
        val question = message?.questions?.singleOrNull()
        if (message != null && question != null) {
            runCatching { return DnsEncoder.encode(message.id, DnsEncoder.responseFlags(message, rcode), listOf(question)) }
        }
        return headerOnly(query, rcode)
    }

    // A reply with only the header: same id and opcode, QR and RA set, all counts zero.
    private fun headerOnly(query: ByteArray, rcode: Int): ByteArray = ByteArray(HEADER_SIZE).also { out ->
        out[0] = query[0]
        out[1] = query[1]
        out[2] = ((query[2].toInt() and 0x79) or 0x80).toByte()
        out[3] = (0x80 or (rcode and 0x0F)).toByte()
    }
}
