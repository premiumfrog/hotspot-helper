package com.hotspothelper.blocking.dns

import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.settings.BlockedResponse
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

// A query answered from the blocklist.
// @param ruleId Long - matching rule, for hit counts
data class BlockedQuery(val tsMillis: Long, val client: IpAddress, val txId: Int, val qname: String, val qtype: Int, val ruleId: Long)

// Block-mode resolver logic: blocklist first, then upstream, SERVFAIL when upstream is silent.
// Rules and the response style can change while it runs; reads are lock-free volatile swaps.
// @param upstream UpstreamDns - forwarder for allowed names
// @param clock () -> Long - wall clock in ms
class BlockingDnsResolver(
    private val upstream: UpstreamDns,
    private val clock: () -> Long = System::currentTimeMillis,
) : DnsHandler {
    @Volatile
    var matcher: BlocklistMatcher = BlocklistMatcher.EMPTY

    @Volatile
    var blockedResponse: BlockedResponse = BlockedResponse.ZERO_ADDRESS

    private val _blocked =
        MutableSharedFlow<BlockedQuery>(extraBufferCapacity = EVENT_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // Blocked lookups, for marking DNS events and counting rule hits.
    val blocked: SharedFlow<BlockedQuery> = _blocked.asSharedFlow()

    override suspend fun handle(query: ByteArray, client: IpAddress, tcp: Boolean): ByteArray? =
        when (val decision = DnsResponder.decide(query, client, matcher, blockedResponse)) {
            DnsDecision.Ignore -> null
            is DnsDecision.Respond -> {
                val rule = decision.blockedBy
                val question = decision.question
                if (rule != null && question != null) {
                    val txId = (query[0].toInt() and 0xFF shl 8) or (query[1].toInt() and 0xFF)
                    _blocked.tryEmit(BlockedQuery(clock(), client, txId, question.name, question.type, rule.id))
                }
                decision.bytes
            }
            is DnsDecision.Forward -> upstream.exchange(query, tcp) ?: DnsResponder.servfail(query)
        }

    private companion object {
        const val EVENT_BUFFER = 256
    }
}
