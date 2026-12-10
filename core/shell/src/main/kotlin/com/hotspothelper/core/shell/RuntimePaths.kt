package com.hotspothelper.core.shell

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// Files the privileged side and the app share: pidfiles and the teardown script.
// Kept in noBackupFilesDir so they never enter a backup, and in one place so cleanup finds them.
@Singleton
class RuntimePaths @Inject constructor(
    @ApplicationContext context: Context,
) {
    val runDir: File = File(context.noBackupFilesDir, "run")
    val tcpdumpPidFile: File get() = File(runDir, "tcpdump.pid")
    val watchdogPidFile: File get() = File(runDir, "watchdog.pid")
    val teardownScript: File get() = File(runDir, "teardown.sh")
    val nativeLibraryDir: File = File(context.applicationInfo.nativeLibraryDir)
    val tcpdumpBinary: File get() = File(nativeLibraryDir, TcpdumpArguments.LIBRARY_NAME)
    val packageName: String = context.packageName

    fun ensureRunDir(): File = runDir.apply { mkdirs() }
}
