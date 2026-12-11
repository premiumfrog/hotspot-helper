package com.hotspothelper.app

import android.app.Application
import com.hotspothelper.core.shell.LibsuCommandRunner
import com.hotspothelper.service.StartupReconciler
import com.hotspothelper.service.schedule.ScheduleAlarms
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

// Process entry point.
// Configures the privileged shell, then undoes any block-mode state a previous crash left behind.
@HiltAndroidApp
class HotspotHelperApp : Application() {
    @Inject lateinit var reconciler: StartupReconciler

    @Inject lateinit var schedule: ScheduleAlarms

    // Lives as long as the process; reconciliation must finish even if no screen is open.
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        LibsuCommandRunner.configureDefaults()
        super.onCreate()
        appScope.launch { reconciler.run() }
        schedule.observe(appScope)
    }
}
