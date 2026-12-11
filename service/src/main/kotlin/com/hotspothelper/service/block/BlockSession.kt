package com.hotspothelper.service.block

import com.hotspothelper.blocking.BlockModeController
import com.hotspothelper.blocking.BlockReport
import com.hotspothelper.blocking.dns.BlockingDnsResolver
import com.hotspothelper.blocking.dns.BlocklistMatcher
import com.hotspothelper.blocking.dns.DnsResolverServer
import com.hotspothelper.blocking.dns.PlainUpstreamDns
import com.hotspothelper.blocking.netfilter.BlockPlan
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.net.IpAddress
import com.hotspothelper.core.model.rule.ValidatedRule
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.core.netinfo.UpstreamDnsProvider
import com.hotspothelper.data.rule.RuleRepository
import com.hotspothelper.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

// Block mode for one session: the resolver, the netfilter rules, live rule updates and hit counting.
// @param hotspot HotspotState.On - interface and subnets the rules apply to
// @param onBlocked suspend (PendingBlock) -> Unit - feeds the pipeline's blocked-query matcher
class BlockSession(
    private val hotspot: HotspotState.On,
    private val controller: BlockModeController,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val systemDns: () -> List<IpAddress>,
    private val systemDnsUpdates: Flow<List<IpAddress>>,
    private val onBlocked: suspend (PendingBlock) -> Unit,
) {
    private val hits = RuleHitTracker()

    @Volatile
    private var upstreams: List<IpAddress> = emptyList()

    @Volatile
    private var configured: List<IpAddress> = emptyList()

    // Rules currently in the resolver and netfilter; rule edits and the schedule tick both write it, under the lock.
    private var applied: List<ValidatedRule> = emptyList()
    private val reapplyLock = Mutex()

    private val resolver = BlockingDnsResolver(PlainUpstreamDns(servers = { configured.ifEmpty { upstreams } }))
    private var server: DnsResolverServer? = null

    // Starts the resolver, then the netfilter rules, so redirected queries always find a listener.
    // On failure everything started here is stopped again before the exception propagates.
    suspend fun start(scope: CoroutineScope): BlockReport {
        val config = settings.current()
        applySettings(config)
        upstreams = usable(systemDns())
        val enabled = rules.enabledValidated()
        applied = enabled
        resolver.matcher = BlocklistMatcher(enabled.filterIsInstance<ValidatedRule.Domain>())
        val listener = DnsResolverServer(BlockPlan.DEFAULT_RESOLVER_PORT, ::isHotspotClient, resolver)
        withContext(Dispatchers.IO) { listener.start() }
        server = listener
        val report = try {
            controller.enable(plan(enabled), config.offloadHandling)
        } catch (e: Exception) {
            listener.stop()
            server = null
            throw e
        }
        watch(scope)
        return report
    }

    // Removes the rules first so clients fall back to normal DNS before the listener closes.
    suspend fun stop() = withContext(NonCancellable) {
        try {
            controller.disable()
        } finally {
            server?.stop()
            server = null
            flushHits(final = true)
        }
    }

    private fun watch(scope: CoroutineScope) {
        scope.launch {
            resolver.blocked.collect { query ->
                hits.onResolverBlock(query.ruleId)
                onBlocked(PendingBlock(query.tsMillis, query.client.toCanonicalString(), query.qname))
            }
        }
        scope.launch { rules.observeAll().drop(1).collect { reapply(force = true) } }
        // Schedules open and close on the minute; re-checking each minute only runs shell commands when the set changed.
        scope.launch {
            while (isActive) {
                delay(SCHEDULE_TICK_MS - System.currentTimeMillis() % SCHEDULE_TICK_MS)
                reapply(force = false)
            }
        }
        scope.launch { settings.settings.distinctUntilChanged().collect(::applySettings) }
        scope.launch { systemDnsUpdates.collect { upstreams = usable(it) } }
        scope.launch {
            while (isActive) {
                delay(HIT_INTERVAL_MS)
                flushHits(final = false)
            }
        }
    }

    private suspend fun reapply(force: Boolean) = reapplyLock.withLock {
        val enabled = rules.enabledValidated()
        if (!force && enabled == applied) return@withLock
        applied = enabled
        resolver.matcher = BlocklistMatcher(enabled.filterIsInstance<ValidatedRule.Domain>())
        controller.update(plan(enabled))
    }

    private suspend fun flushHits(final: Boolean) {
        // Counters cannot be read once the chains are gone, so the final flush only carries resolver hits.
        val counters = if (final) emptyMap() else runCatching { controller.ruleHits() }.getOrDefault(emptyMap())
        val deltas = hits.drain(counters)
        runCatching { rules.addHits(deltas) }
    }

    private fun applySettings(config: AppSettings) {
        resolver.blockedResponse = config.blockedResponse
        configured = usable(config.upstreamDns.mapNotNull(IpAddress::parse))
    }

    private fun plan(enabled: List<ValidatedRule>) = BlockPlan(
        iface = hotspot.iface,
        hostRules = enabled.filterIsInstance<ValidatedRule.Host>(),
        deviceRules = enabled.filterIsInstance<ValidatedRule.Device>(),
    )

    private fun isHotspotClient(address: IpAddress): Boolean =
        address != hotspot.gateway && (address in hotspot.subnet || hotspot.ipv6Prefixes.any { address in it })

    // The phone's own hotspot address as upstream would loop queries back into the resolver.
    private fun usable(servers: List<IpAddress>): List<IpAddress> = servers.filter { it != hotspot.gateway && !isHotspotClient(it) }

    private companion object {
        const val HIT_INTERVAL_MS = 10_000L
        const val SCHEDULE_TICK_MS = 60_000L
    }
}

// Creates a BlockSession per capture session with the singletons it needs.
class BlockSessionFactory @Inject constructor(
    private val controller: BlockModeController,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val systemDns: UpstreamDnsProvider,
) {
    // @param hotspot HotspotState.On - hotspot the session captures
    // @param onBlocked suspend (PendingBlock) -> Unit - receives each resolver block
    fun create(hotspot: HotspotState.On, onBlocked: suspend (PendingBlock) -> Unit) =
        BlockSession(hotspot, controller, rules, settings, systemDns::current, systemDns.updates(), onBlocked)
}
