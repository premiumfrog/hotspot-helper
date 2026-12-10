package com.hotspothelper.blocking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

// Runs block-mode teardown once after boot in case the phone restarted mid-session.
// iptables rules do not survive a reboot, but the offload setting does.
@AndroidEntryPoint
class BootCleanupReceiver : BroadcastReceiver() {
    @Inject
    lateinit var controller: BlockModeController

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(TIMEOUT_MS) { controller.reconcile() }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        // Stays inside the broadcast's time budget.
        const val TIMEOUT_MS = 8_000L
    }
}
