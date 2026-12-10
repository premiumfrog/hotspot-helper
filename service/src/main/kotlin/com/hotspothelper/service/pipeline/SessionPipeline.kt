package com.hotspothelper.service.pipeline

import com.hotspothelper.capture.CapturedRecord
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.event.toFeedItem
import com.hotspothelper.data.event.EventBatch
import com.hotspothelper.parser.analyzer.AnalyzerStats
import com.hotspothelper.parser.analyzer.TrafficAnalyzer
import com.hotspothelper.service.block.BlockedQueryMatcher
import com.hotspothelper.service.block.PendingBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Where a pipeline sends its output. Kept as an interface so the pipeline is tested without Room.
interface PipelineSink {
    suspend fun store(batch: EventBatch)

    // Marks an already stored event as blocked; called for blocks no batch matched in time.
    suspend fun markStoredBlocked(block: PendingBlock)

    fun live(items: List<FeedItem>)
}

// Parses one session's records and writes them in batches.
// The analyzer, batcher and block matcher share one lock: the parse loop and the flush loop never touch them at once.
// @param records ReceiveChannel<CapturedRecord> - capture output, closed when tcpdump ends
// @param analyzer TrafficAnalyzer - per-session protocol state
// @param sink PipelineSink - storage and live feed
// @param clock () -> Long - wall clock in ms
class SessionPipeline(
    private val records: ReceiveChannel<CapturedRecord>,
    private val analyzer: TrafficAnalyzer,
    private val sink: PipelineSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val flushIntervalMs: Long = FLUSH_INTERVAL_MS,
) {
    private val lock = Mutex()
    private val batcher = EventBatcher()
    private val blocks = BlockedQueryMatcher()
    private var parseJob: Job? = null
    private var flushJob: Job? = null

    @Volatile
    var stats: AnalyzerStats = AnalyzerStats(0, 0, 0)
        private set

    // @param scope CoroutineScope - session scope; cancelling it abandons unflushed events, so call finish() instead
    fun start(scope: CoroutineScope) {
        check(parseJob == null) { "already started" }
        parseJob = scope.launch {
            for (captured in records) {
                lock.withLock {
                    batcher.add(analyzer.parse(captured.record, captured.ref))
                    stats = analyzer.stats
                }
            }
        }
        flushJob = scope.launch {
            while (isActive) {
                delay(flushIntervalMs)
                flush()
            }
        }
    }

    suspend fun onBlocked(block: PendingBlock) = lock.withLock { blocks.add(block) }

    // Waits for the record channel to drain, flushes open state from the analyzer and writes the last batch.
    // The capture must already be stopped, or this waits until it ends.
    suspend fun finish() {
        parseJob?.join()
        flushJob?.cancel()
        lock.withLock { batcher.add(analyzer.finish()) }
        flush()
        lock.withLock { blocks.expire(Long.MAX_VALUE) }.forEach { sink.markStoredBlocked(it) }
    }

    // One flush: drain under the lock, write and publish outside it so parsing keeps going during I/O.
    internal suspend fun flush() {
        val (batch, expired) = lock.withLock {
            batcher.add(analyzer.drainUpdates())
            val drained = batcher.drain()
            drained.copy(dns = blocks.mark(drained.dns)) to blocks.expire(clock())
        }
        if (!batch.isEmpty) {
            sink.store(batch)
            val items = batch.dns.map { it.toFeedItem() } + batch.http.map { it.toFeedItem() } + batch.tls.map { it.toFeedItem() }
            if (items.isNotEmpty()) sink.live(items.sortedWith(compareBy({ it.tsMicros }, { it.id })))
        }
        expired.forEach { sink.markStoredBlocked(it) }
    }

    private companion object {
        const val FLUSH_INTERVAL_MS = 250L
    }
}
