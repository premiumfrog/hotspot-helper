package com.hotspothelper.core.shell

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

// Binds and unbinds the privileged capture process from the app.
// RootService binding must happen on the main thread; this wraps that in a suspend call.
@Singleton
class PrivilegedCaptureClient @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var connection: ServiceConnection? = null

    // Binds (or reuses the binding) and returns the remote interface.
    suspend fun connect(): IPrivilegedCapture = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                    if (continuation.isActive) continuation.resume(IPrivilegedCapture.Stub.asInterface(service))
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    connection = null
                }
            }
            connection?.let { RootService.unbind(it) }
            connection = conn
            RootService.bind(Intent(context, PrivilegedCaptureService::class.java), conn)
            continuation.invokeOnCancellation { disconnectOnMain(conn) }
        }
    }

    // Unbinds; the privileged process stops tcpdump in onUnbind.
    suspend fun disconnect() = withContext(Dispatchers.Main) {
        connection?.let { disconnectOnMain(it) }
    }

    private fun disconnectOnMain(conn: ServiceConnection) {
        RootService.unbind(conn)
        if (connection === conn) connection = null
    }
}
