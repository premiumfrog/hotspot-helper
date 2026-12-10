package com.hotspothelper.blocking

import android.os.Process
import com.hotspothelper.blocking.netfilter.BlockPlan
import com.hotspothelper.blocking.netfilter.IptablesRuleBuilder
import com.hotspothelper.blocking.netfilter.NetfilterExecutor
import com.hotspothelper.blocking.netfilter.OffloadSetting
import com.hotspothelper.blocking.netfilter.OffloadValue
import com.hotspothelper.blocking.netfilter.RuleCounterParser
import com.hotspothelper.blocking.netfilter.TeardownScript
import com.hotspothelper.blocking.netfilter.Watchdog
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.model.port.DiagnosticsProbe
import com.hotspothelper.core.model.port.OffloadStatus
import com.hotspothelper.core.model.settings.OffloadHandling
import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.RuntimePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// Result of enabling block mode.
// @param ipv6DnsRedirected Boolean - false when IPv6 DNS is dropped because the kernel lacks IPv6 NAT
// @param offloadChanged Boolean - offload was turned off now; the hotspot must restart for it to apply
data class BlockReport(val ipv6DnsRedirected: Boolean, val offloadChanged: Boolean)

// Owns every change block mode makes to the phone: netfilter chains, the offload setting, the watchdog.
// The rulesApplied marker is written before the first change and removed by the teardown script last,
// so a crash at any point leaves enough behind for reconcile() to undo it.
@Singleton
class BlockModeController
    @Inject
    constructor(
        private val runner: CommandRunner,
        private val paths: RuntimePaths,
    ) : DiagnosticsProbe {
        private val executor = NetfilterExecutor(runner)
        private val mutex = Mutex()
        private val marker: File get() = File(paths.runDir, MARKER_NAME)

        // Applies block mode. On any failure everything is torn down again before the exception propagates.
        // @param plan BlockPlan - validated rules
        // @param offload OffloadHandling - whether to disable tethering offload
        suspend fun enable(plan: BlockPlan, offload: OffloadHandling): BlockReport = mutex.withLock {
            if (marker.exists()) teardownLocked()
            val saved = if (offload == OffloadHandling.DISABLE_DURING_BLOCK_MODE) readOffload() else null
            writeScriptAndMarker(plan.iface, saved)
            runner.run(Watchdog.command(Process.myPid(), paths.packageName, paths.teardownScript.path, paths.watchdogPidFile.path))
            try {
                val changeOffload = saved != null && saved != OffloadValue.Value(1)
                if (changeOffload) {
                    val result = runner.run(OffloadSetting.disableCommand())
                    check(result.isSuccess) { "could not disable tethering offload: ${result.stderr.joinToString(" ")}" }
                }
                val report = executor.apply(IptablesRuleBuilder.apply(plan))
                BlockReport(report.ipv6DnsRedirected, changeOffload)
            } catch (e: Exception) {
                // Undo even when the caller was cancelled mid-apply.
                withContext(NonCancellable) { teardownLocked() }
                throw e
            }
        }

        // Re-applies chain contents after a rule edit; jumps are checked, not duplicated.
        suspend fun update(plan: BlockPlan) = mutex.withLock {
            if (marker.exists()) executor.apply(IptablesRuleBuilder.apply(plan))
        }

        // Removes everything block mode added. Safe when block mode is off.
        suspend fun disable() = mutex.withLock { teardownLocked() }

        // Undoes a previous run that did not tear down (crash, kill, reboot). Call before anything else at app start.
        // Returns true when something was cleaned up.
        suspend fun reconcile(): Boolean = mutex.withLock {
            if (!marker.exists()) return@withLock false
            teardownLocked()
            true
        }

        // Packet counts per host rule id, summed over IPv4 and IPv6.
        suspend fun ruleHits(): Map<Long, Long> {
            val outputs = IptablesRuleBuilder.listCounters().map { runner.run(it) }.filter { it.isSuccess }.map { it.stdout }
            return RuleCounterParser.parse(outputs)
        }

        override suspend fun readOffloadStatus(): OffloadStatus {
            val result = runner.run(OffloadSetting.readCommand())
            if (!result.isSuccess) return OffloadStatus(null, result.stderr.joinToString(" ").ifBlank { "settings command failed" })
            return when (val value = OffloadSetting.parse(result.stdout)) {
                null -> OffloadStatus(null, "unexpected value: ${result.stdout.firstOrNull().orEmpty().take(MAX_ECHO)}")
                OffloadValue.Unset -> OffloadStatus(null)
                is OffloadValue.Value -> OffloadStatus(value.raw == 1)
            }
        }

        private suspend fun readOffload(): OffloadValue? {
            val result = runner.run(OffloadSetting.readCommand())
            return if (result.isSuccess) OffloadSetting.parse(result.stdout) else null
        }

        private suspend fun writeScriptAndMarker(iface: InterfaceName, saved: OffloadValue?) = withContext(Dispatchers.IO) {
            val dir = paths.ensureRunDir()
            val script = TeardownScript.render(iface, paths.tcpdumpPidFile.path, marker.path, saved)
            val temp = File(dir, "${paths.teardownScript.name}.tmp")
            temp.writeText(script)
            check(temp.renameTo(paths.teardownScript)) { "could not write the teardown script" }
            marker.writeText(iface.value)
        }

        private suspend fun teardownLocked() {
            runner.run(Watchdog.stopCommand(paths.watchdogPidFile.path))
            val iface = withContext(Dispatchers.IO) { InterfaceName.parse(marker.takeIf { it.isFile }?.readText()) }
            iface?.let { executor.teardown(IptablesRuleBuilder.teardown(it)) }
            // The script also stops tcpdump, restores offload and removes the marker.
            if (paths.teardownScript.isFile) runner.run(TeardownScript.runCommand(paths.teardownScript.path))
            withContext(Dispatchers.IO) { marker.delete() }
        }

        private companion object {
            const val MARKER_NAME = "block.active"
            const val MAX_ECHO = 40
        }
    }
