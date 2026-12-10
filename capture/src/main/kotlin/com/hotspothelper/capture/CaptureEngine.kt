package com.hotspothelper.capture

import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.hotspothelper.core.model.net.InterfaceName
import com.hotspothelper.core.shell.BinaryInstaller
import com.hotspothelper.core.shell.BinaryStatus
import com.hotspothelper.core.shell.IPrivilegedCapture
import com.hotspothelper.core.shell.PrivilegedCaptureClient
import com.hotspothelper.core.shell.RuntimePaths
import com.hotspothelper.core.shell.TcpdumpArguments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// What to capture and where to write it.
// @param iface InterfaceName - hotspot interface
// @param snaplen Int - bytes kept per packet
// @param sessionDir File - directory for capture-NNN.pcap files
// @param rotationBytes Long - size of each pcap file
data class CaptureConfig(val iface: InterfaceName, val snaplen: Int, val sessionDir: File, val rotationBytes: Long)

// A start failure with a message fit for the Error state.
class CaptureStartException(message: String, cause: Throwable? = null) : Exception(message, cause)

// Starts tcpdump in the privileged process and wires its pipe into a CaptureRun.
@Singleton
class CaptureEngine @Inject constructor(
    private val client: PrivilegedCaptureClient,
    private val paths: RuntimePaths,
    private val installer: BinaryInstaller,
) {
    // Verifies the binary, starts tcpdump and begins reading. The caller owns the returned run and must stop it.
    // @param config CaptureConfig - capture parameters
    suspend fun start(config: CaptureConfig): CaptureRun {
        when (withContext(Dispatchers.IO) { installer.verify() }) {
            is BinaryStatus.Ok -> Unit
            BinaryStatus.NotBundled -> throw CaptureStartException(
                "This build has no tcpdump binary. Run tools/build-tcpdump.sh and rebuild.",
            )
            is BinaryStatus.Missing -> throw CaptureStartException("tcpdump is missing from the installed app.")
            is BinaryStatus.ChecksumMismatch -> throw CaptureStartException("tcpdump failed its checksum and was not run.")
        }
        val argv = TcpdumpArguments.build(paths.tcpdumpBinary, config.iface, config.snaplen)
        paths.ensureRunDir()
        val remote = try {
            client.connect()
        } catch (e: SecurityException) {
            throw CaptureStartException("The privileged shell was not granted.", e)
        }
        val (stdout, stderr) = withContext(Dispatchers.IO) { openPipes(remote, argv) }
        return CaptureRun(config, remote, stdout, stderr, onClosed = { client.disconnect() }).also { it.begin() }
    }

    private fun openPipes(remote: IPrivilegedCapture, argv: List<String>): Pair<ParcelFileDescriptor, ParcelFileDescriptor?> = try {
        val stdout = remote.start(argv.toTypedArray(), paths.tcpdumpPidFile.path)
        stdout to remote.takeStderr()
    } catch (e: RemoteException) {
        throw CaptureStartException("The privileged process could not start tcpdump.", e)
    } catch (e: IllegalArgumentException) {
        throw CaptureStartException("tcpdump arguments were rejected: ${e.message}", e)
    }
}
