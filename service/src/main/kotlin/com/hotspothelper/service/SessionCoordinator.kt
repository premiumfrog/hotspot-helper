package com.hotspothelper.service

import com.hotspothelper.capture.CaptureConfig
import com.hotspothelper.capture.CaptureEngine
import com.hotspothelper.capture.CaptureRun
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.event.FeedItem
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.model.port.LiveEventSource
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.CaptureStats
import com.hotspothelper.core.model.session.SessionState
import com.hotspothelper.core.model.session.StopReason
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.data.event.EventBatch
import com.hotspothelper.data.event.EventRepository
import com.hotspothelper.data.retention.RetentionManager
import com.hotspothelper.data.session.SessionFiles
import com.hotspothelper.data.session.SessionRepository
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.data.storage.StorageGuard
import com.hotspothelper.parser.analyzer.AnalyzerConfig
import com.hotspothelper.parser.analyzer.TrafficAnalyzer
import com.hotspothelper.service.block.BlockSession
import com.hotspothelper.service.block.BlockSessionFactory
import com.hotspothelper.service.block.PendingBlock
import com.hotspothelper.service.pipeline.EventIdAllocator
import com.hotspothelper.service.pipeline.PipelineSink
import com.hotspothelper.service.pipeline.SessionPipeline
import com.hotspothelper.service.state.SessionCommand
import com.hotspothelper.service.state.SessionEffect
import com.hotspothelper.service.state.SessionStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

// Pieces of a running session, torn down together.
private class ActiveSession(
    val id: Long,
    val iface: String,
    val run: CaptureRun,
    val pipeline: SessionPipeline,
    val block: BlockSession?,
    val job: Job,
)

// Owns the session lifecycle. Every state change goes through SessionStateMachine; this class runs the effects.
// It outlives HelperService's binding so the UI and the service observe one source of truth.
@Singleton
class SessionCoordinator @Inject constructor(
    private val hotspot: HotspotStateSource,
    private val engine: CaptureEngine,
    private val sessions: SessionRepository,
    private val eventStore: EventRepository,
    private val settings: SettingsRepository,
    private val retention: RetentionManager,
    private val storage: StorageGuard,
    private val files: SessionFiles,
    private val blockSessions: BlockSessionFactory,
) : LiveEventSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    private val _stats = MutableStateFlow(CaptureStats())
    private val _events =
        MutableSharedFlow<List<FeedItem>>(extraBufferCapacity = LIVE_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _newDevices = MutableSharedFlow<List<ClientRecord>>(extraBufferCapacity = LIVE_BUFFER)
    private var active: ActiveSession? = null
    private var startJob: Job? = null

    val state: StateFlow<SessionState> = _state.asStateFlow()
    val stats: StateFlow<CaptureStats> = _stats.asStateFlow()
    override val events: SharedFlow<List<FeedItem>> = _events.asSharedFlow()

    // Devices stored for the first time ever; HelperService turns them into alerts.
    val newDevices: SharedFlow<List<ClientRecord>> = _newDevices.asSharedFlow()

    // @return Boolean - false when a session is already starting, running or stopping
    fun start(mode: CaptureMode): Boolean = dispatch(SessionCommand.Start(mode))

    fun stop(reason: StopReason): Boolean = dispatch(SessionCommand.Stop(reason))

    fun dismissError(): Boolean = dispatch(SessionCommand.DismissError)

    // Applies a command and launches its effect. Synchronized so concurrent stops and late starts cannot interleave.
    @Synchronized
    private fun dispatch(command: SessionCommand): Boolean {
        val transition = SessionStateMachine.reduce(_state.value, command)
        if (!transition.accepted) return false
        _state.value = transition.state
        when (transition.effect) {
            SessionEffect.BEGIN_START -> (transition.state as? SessionState.Starting)?.let { startJob = scope.launch { runStart(it.mode) } }
            SessionEffect.BEGIN_STOP -> (transition.state as? SessionState.Stopping)?.let { stopping ->
                val pendingStart = startJob
                scope.launch { runStop(stopping.reason, pendingStart) }
            }
            // The stop job joins the start job and then tears down whatever it left in `active`.
            SessionEffect.DISCARD_LATE_START, SessionEffect.NONE -> Unit
        }
        return true
    }

    private suspend fun runStart(mode: CaptureMode) {
        var sessionId: Long? = null
        var run: CaptureRun? = null
        var block: BlockSession? = null
        val job = SupervisorJob(scope.coroutineContext[Job])
        val sessionScope = CoroutineScope(scope.coroutineContext + job)
        try {
            val on = awaitHotspot()
            check(!storage.isLow()) { "Less than ${AppSettings.LOW_STORAGE_GUARD_MB} MB of storage is free. Free up space first." }
            val config = settings.current()
            retention.enforce(runningId = null)
            val startedAt = System.currentTimeMillis()
            val id = sessions.create(on.iface.value, on.subnet.toString(), mode, startedAt).also { sessionId = it }
            val captureRun = engine.start(
                CaptureConfig(on.iface, config.snaplen.bytes, files.dir(id), config.rotationSizeMb * StorageGuard.BYTES_PER_MB),
            ).also { run = it }
            val analyzer = TrafficAnalyzer(
                AnalyzerConfig(id, listOf(on.subnet) + on.ipv6Prefixes, setOf(on.gateway)),
                EventIdAllocator(id)::next,
            )
            val pipeline = SessionPipeline(captureRun.records, analyzer, sink(id))
            pipeline.start(sessionScope)
            if (mode == CaptureMode.BLOCKING) {
                block = blockSessions.create(on, pipeline::onBlocked).also { it.start(sessionScope) }
            }
            val session = ActiveSession(id, on.iface.value, captureRun, pipeline, block, job)
            synchronized(this) {
                active = session
                dispatch(SessionCommand.StartSucceeded(id, on.iface.value, startedAt))
            }
            watch(session, on, sessionScope)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { abandonStart(sessionId, run, block, job, StopReason.START_CANCELLED) }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) { abandonStart(sessionId, run, block, job, StopReason.START_CANCELLED) }
            dispatch(SessionCommand.StartFailed(e.message ?: e.javaClass.simpleName))
        }
    }

    // Waits briefly for detection to settle, since the monitor may only start polling when first observed.
    private suspend fun awaitHotspot(): HotspotState.On {
        hotspot.refresh()
        val settled = withTimeoutOrNull(HOTSPOT_WAIT_MS) { hotspot.state.first { it is HotspotState.On } }
        return settled as? HotspotState.On ?: error("The hotspot is off or has no address yet. Turn it on and try again.")
    }

    private suspend fun abandonStart(sessionId: Long?, run: CaptureRun?, block: BlockSession?, job: Job, reason: StopReason) {
        runCatching { block?.stop() }
        runCatching { run?.stop() }
        job.cancel()
        sessionId?.let { id -> runCatching { sessions.finish(id, System.currentTimeMillis(), reason) } }
    }

    private suspend fun runStop(reason: StopReason, pendingStart: Job?) {
        pendingStart?.cancelAndJoin()
        val session = synchronized(this) { active.also { active = null } }
        val failure = session?.let { runCatching { teardown(it, reason) }.exceptionOrNull() }
        _stats.value = CaptureStats()
        if (failure == null) {
            dispatch(SessionCommand.StopCompleted)
        } else {
            dispatch(SessionCommand.StopFailed("Stopping did not finish cleanly: ${failure.message}"))
        }
    }

    // Order matters: rules come off first so clients regain normal networking, then capture drains and is stored.
    private suspend fun teardown(session: ActiveSession, reason: StopReason) = withContext(NonCancellable) {
        val blockFailure = session.block?.let { runCatching { it.stop() }.exceptionOrNull() }
        session.run.stop()
        session.pipeline.finish()
        session.job.cancel()
        val counters = session.run.counters.value
        sessions.updateCounters(session.id, counters.packets, counters.bytes, counters.pcapFiles)
        sessions.finish(session.id, System.currentTimeMillis(), reason)
        runCatching { retention.enforce(runningId = null) }
        blockFailure?.let { throw it }
    }

    // Stop triggers while capturing: hotspot changes, low storage, tcpdump ending; plus periodic counters.
    private fun watch(session: ActiveSession, started: HotspotState.On, sessionScope: CoroutineScope) {
        sessionScope.launch {
            hotspot.state.collect { current ->
                when {
                    current is HotspotState.Off -> stop(StopReason.HOTSPOT_OFF)
                    current is HotspotState.On && current.iface != started.iface -> stop(StopReason.INTERFACE_CHANGED)
                }
            }
        }
        sessionScope.launch {
            session.run.ended.await()
            stop(StopReason.CAPTURE_ENDED)
        }
        sessionScope.launch {
            var ticks = 0L
            while (isActive) {
                delay(STATS_INTERVAL_MS)
                publishStats(session)
                if (++ticks % STORAGE_EVERY_TICKS == 0L && storage.isLow()) stop(StopReason.LOW_STORAGE)
                if (ticks % PERSIST_EVERY_TICKS == 0L) {
                    val c = session.run.counters.value
                    runCatching { sessions.updateCounters(session.id, c.packets, c.bytes, c.pcapFiles) }
                }
            }
        }
    }

    private fun publishStats(session: ActiveSession) {
        val counters = session.run.counters.value
        val analyzer = session.pipeline.stats
        _stats.value = CaptureStats(
            packets = counters.packets,
            bytes = counters.bytes,
            droppedByKernel = counters.tcpdump.droppedByKernel,
            receivedByFilter = counters.tcpdump.receivedByFilter,
            parserBacklogDropped = counters.parserBacklogDropped,
            malformedPackets = analyzer.malformed,
            pcapFiles = counters.pcapFiles,
        )
    }

    private fun sink(sessionId: Long) = object : PipelineSink {
        override suspend fun store(batch: EventBatch) {
            val fresh = eventStore.insert(batch)
            if (fresh.isNotEmpty()) _newDevices.tryEmit(fresh)
        }

        override suspend fun markStoredBlocked(block: PendingBlock) {
            runCatching { eventStore.markBlocked(sessionId, block.clientIp, block.qname, block.tsMillis) }
        }

        override fun live(items: List<FeedItem>) {
            _events.tryEmit(items)
        }
    }

    private companion object {
        const val LIVE_BUFFER = 64
        const val HOTSPOT_WAIT_MS = 5_000L
        const val STATS_INTERVAL_MS = 1_000L
        const val STORAGE_EVERY_TICKS = 15L
        const val PERSIST_EVERY_TICKS = 5L
    }
}
