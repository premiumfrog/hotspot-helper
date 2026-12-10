package com.hotspothelper.core.shell

import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import com.topjohnwu.superuser.ipc.RootService
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

// Runs in libsu's privileged process and owns the tcpdump child.
// tcpdump output is copied into pipes created here, so files stay owned by the app.
class PrivilegedCaptureService : RootService() {
    private val binder = CaptureBinder()

    override fun onBind(intent: Intent): IBinder = binder

    override fun onUnbind(intent: Intent): Boolean {
        binder.stop()
        return false
    }

    override fun onDestroy() {
        binder.stop()
        super.onDestroy()
    }

    private class CaptureBinder : IPrivilegedCapture.Stub() {
        private val lock = Any()
        private var process: java.lang.Process? = null
        private var stderrRead: ParcelFileDescriptor? = null
        private var pidFile: File? = null
        private var tcpdumpPid = -1

        override fun start(argv: Array<String>, pidFilePath: String): ParcelFileDescriptor = synchronized(lock) {
            TcpdumpArguments.check(argv.toList())?.let { throw IllegalArgumentException(it) }
            require(TcpdumpArguments.checkPidFile(pidFilePath)) { "bad pidfile" }
            require(File(argv[0]).isFile) { "tcpdump binary missing" }
            stopLocked()

            val pid = File(pidFilePath).apply { parentFile?.mkdirs() }
            // argv travels as positional parameters, never spliced into the script text.
            val command = listOf("sh", "-c", "echo \$\$ > \"\$0\" && exec \"\$@\"", pid.path) + argv
            val child = ProcessBuilder(command).start()
            child.outputStream.close()
            val out = ParcelFileDescriptor.createPipe()
            val err = ParcelFileDescriptor.createPipe()
            pump("tcpdump-stdout", child.inputStream, ParcelFileDescriptor.AutoCloseOutputStream(out[1])) {
                // Reader gone (app died or stopped): tcpdump must not outlive it.
                synchronized(lock) { if (process === child) stopLocked() }
            }
            pump("tcpdump-stderr", child.errorStream, ParcelFileDescriptor.AutoCloseOutputStream(err[1])) {}
            process = child
            pidFile = pid
            stderrRead = err[0]
            tcpdumpPid = readPid(pid)
            out[0]
        }

        override fun takeStderr(): ParcelFileDescriptor? = synchronized(lock) {
            stderrRead.also { stderrRead = null }
        }

        override fun requestStats() {
            val pid = synchronized(lock) { tcpdumpPid }
            if (pid > 0) Process.sendSignal(pid, SIGUSR1)
        }

        override fun stop() = synchronized(lock) { stopLocked() }

        override fun pid(): Int = synchronized(lock) { tcpdumpPid }

        private fun stopLocked() {
            val child = process ?: return
            process = null
            if (tcpdumpPid > 0) Process.sendSignal(tcpdumpPid, SIGTERM)
            if (!child.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS)) child.destroyForcibly()
            runCatching { stderrRead?.close() }
            stderrRead = null
            pidFile?.delete()
            pidFile = null
            tcpdumpPid = -1
        }

        private fun readPid(file: File): Int {
            repeat(PID_POLL_ATTEMPTS) {
                file.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()?.let { return it }
                Thread.sleep(PID_POLL_INTERVAL_MS)
            }
            return -1
        }

        private fun pump(name: String, input: InputStream, output: OutputStream, onEnd: () -> Unit) {
            Thread({
                try {
                    input.use { i -> output.use { o -> i.copyTo(o, COPY_BUFFER) } }
                } catch (_: java.io.IOException) {
                    // EPIPE when the reader closes; handled by onEnd.
                } finally {
                    onEnd()
                }
            }, name).apply { isDaemon = true }.start()
        }
    }

    private companion object {
        const val SIGTERM = 15
        const val SIGUSR1 = 10
        const val STOP_GRACE_MS = 2_000L
        const val PID_POLL_ATTEMPTS = 20
        const val PID_POLL_INTERVAL_MS = 50L
        const val COPY_BUFFER = 64 * 1024
    }
}
