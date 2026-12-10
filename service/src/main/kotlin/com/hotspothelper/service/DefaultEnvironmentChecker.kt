package com.hotspothelper.service

import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.port.CheckResult
import com.hotspothelper.core.model.port.EnvironmentChecker
import com.hotspothelper.core.model.port.EnvironmentReport
import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.shell.BinaryInstaller
import com.hotspothelper.core.shell.BinaryStatus
import com.hotspothelper.core.shell.CommandRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

// Setup screen checks: privileged shell, bundled tcpdump, hotspot. Read-only.
class DefaultEnvironmentChecker @Inject constructor(
    private val runner: CommandRunner,
    private val installer: BinaryInstaller,
    private val hotspot: HotspotStateSource,
) : EnvironmentChecker {
    override suspend fun check(): EnvironmentReport = EnvironmentReport(
        privilegedShell = shell(),
        tcpdump = tcpdump(),
        hotspot = hotspotCheck(),
    )

    private suspend fun shell(): CheckResult = if (runCatching { runner.isPrivileged() }.getOrDefault(false)) {
        CheckResult.Ok("Root shell granted")
    } else {
        CheckResult.Failed("No root shell", "Grant root to Hotspot Helper in your root manager, then check again.")
    }

    private suspend fun tcpdump(): CheckResult = when (withContext(Dispatchers.IO) { installer.verify() }) {
        is BinaryStatus.Ok -> CheckResult.Ok("Bundled tcpdump verified")
        BinaryStatus.NotBundled -> CheckResult.Failed(
            "This build has no tcpdump",
            "Build it with tools/build-tcpdump.sh and reinstall the app.",
        )
        is BinaryStatus.Missing -> CheckResult.Failed("tcpdump is missing", "Reinstall the app.")
        is BinaryStatus.ChecksumMismatch -> CheckResult.Failed(
            "tcpdump failed its checksum",
            "Reinstall the app. It will not be run until the checksum matches.",
        )
    }

    private suspend fun hotspotCheck(): CheckResult {
        hotspot.refresh()
        val state = withTimeoutOrNull(HOTSPOT_WAIT_MS) { hotspot.state.first { it !is HotspotState.Starting } } ?: hotspot.state.value
        return when (state) {
            is HotspotState.On -> CheckResult.Ok("${state.iface.value} · ${state.subnet}")
            HotspotState.Starting -> CheckResult.Failed("Hotspot is starting", "Wait a moment, then check again.")
            HotspotState.Off -> CheckResult.Failed("Hotspot is off", "Turn on the Wi-Fi hotspot, then check again.")
        }
    }

    private companion object {
        const val HOTSPOT_WAIT_MS = 3_000L
    }
}
