package com.hotspothelper.capture

import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.hotspothelper.core.shell.IPrivilegedCapture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

// Live counters for one capture.
data class CaptureCounters(
    val packets: Long = 0,
    val bytes: Long = 0,
    val parserBacklogDropped: Long = 0,
    val pcapFiles: Int = 0,
    val tcpdump: TcpdumpCounters = TcpdumpCounters(),
    val tcpdumpError: String? = null,
)

// One running tcpdump: records for the parser, counters for the UI, and a single stop path.
// Created only by CaptureEngine.
class CaptureRun internal constructor(
    val config: CaptureConfig,
    private val remote: IPrivilegedCapture,
    private val stdout: ParcelFileDescriptor,
    private val stderr: ParcelFileDescriptor?,
    private val onClosed: suspend () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<CapturedRecord>(PARSER_BACKLOG)
    private val stderrParser = TcpdumpStderrParser()
    private val stopped = AtomicBoolean(false)
    private val end = CompletableDeferred<PipeEnd>()
    private val pipe = PcapPipeReader(
        input = ParcelFileDescriptor.AutoCloseInputStream(stdout),
        openWriter = { header -> RotatingPcapWriter(config.sessionDir, config.rotationBytes, header.snaplen, header.linkType) },
        offer = { channel.trySend(it).isSuccess },
    )
    private val _counters = MutableStateFlow(CaptureCounters())

    // Records in capture order; closed when tcpdump's output ends.
    val records: ReceiveChannel<CapturedRecord> get() = channel

    val counters: StateFlow<CaptureCounters> = _counters.asStateFlow()

    // Completes when tcpdump's output ends, for any reason.
    val ended: Deferred<PipeEnd> get() = end

    internal fun begin() {
        thread(name = "pcap-reader", isDaemon = true) {
            val result = pipe.run()
            channel.close()
            publish()
            end.complete(result)
        }
        stderr?.let { pfd ->
            thread(name = "tcpdump-stderr", isDaemon = true) {
                runCatching {
                    BufferedReader(InputStreamReader(ParcelFileDescriptor.AutoCloseInputStream(pfd))).useLines { lines ->
                        lines.forEach { line -> synchronized(stderrParser) { stderrParser.accept(line) } }
                    }
                }
            }
        }
        scope.launch { tick() }
    }

    // Stops tcpdump, waits for the reader to drain, and releases the privileged binding. Idempotent.
    suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        withContext(Dispatchers.IO) { runCatching { remote.stop() } }
        if (withTimeoutOrNull(DRAIN_TIMEOUT_MS) { end.await() } == null) {
            // tcpdump did not close its output: close our end so the reader thread ends.
            runCatching { stdout.close() }
            withTimeoutOrNull(DRAIN_TIMEOUT_MS) { end.await() }
        }
        publish()
        scope.cancel()
        runCatching { stderr?.close() }
        onClosed()
    }

    private suspend fun tick() {
        var sinceStats = 0L
        while (scope.isActive && !end.isCompleted) {
            delay(FLUSH_INTERVAL_MS)
            pipe.flush()
            sinceStats += FLUSH_INTERVAL_MS
            if (sinceStats >= STATS_INTERVAL_MS) {
                sinceStats = 0
                // tcpdump prints its counters to stderr on SIGUSR1.
                try {
                    remote.requestStats()
                } catch (_: RemoteException) {
                    // The privileged process died; the reader sees end of stream shortly.
                }
            }
            publish()
        }
    }

    private fun publish() {
        val (tcpdump, error) = synchronized(stderrParser) { stderrParser.counters to stderrParser.lastError }
        _counters.value = CaptureCounters(
            packets = pipe.packets.get(),
            bytes = pipe.bytes.get(),
            parserBacklogDropped = pipe.backlogDropped.get(),
            pcapFiles = pipe.filesWritten,
            tcpdump = tcpdump,
            tcpdumpError = error,
        )
    }

    private companion object {
        const val PARSER_BACKLOG = 4096
        const val FLUSH_INTERVAL_MS = 500L
        const val STATS_INTERVAL_MS = 5_000L
        const val DRAIN_TIMEOUT_MS = 3_000L
    }
}
