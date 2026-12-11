package com.hotspothelper.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hotspothelper.app.ui.AppRoot
import com.hotspothelper.app.ui.HotspotTheme
import com.hotspothelper.app.ui.RootNotice
import com.hotspothelper.app.ui.isDark
import com.hotspothelper.data.settings.SettingsRepository
import com.hotspothelper.service.watcher.WatcherService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

// Single activity hosting every screen.
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    // The capture notification carries the Stop action, so ask for it once; capture still works if denied.
    @Inject lateinit var settings: SettingsRepository

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestNotificationsIfNeeded()
        startWatcherWhenOn()
        val looks = settings.settings.map { it.theme to it.rootNoticeSeen }.distinctUntilChanged()
        setContent {
            // Null until DataStore answers, so the saved theme never flashes the default first.
            val look by looks.collectAsStateWithLifecycle(initialValue = null)
            val (choice, noticeSeen) = look ?: return@setContent
            val dark = choice.isDark()
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            HotspotTheme(choice) {
                AppRoot()
                if (!noticeSeen) RootNotice(onDismiss = { lifecycleScope.launch { settings.setRootNoticeSeen() } })
            }
        }
    }

    // Starts the opt-in watcher while the app is in front, where Android allows starting a foreground service.
    // It stops itself when switched off.
    private fun startWatcherWhenOn() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.settings.map { it.alwaysOnWatcher }.distinctUntilChanged().collect { on ->
                    if (on) WatcherService.start(this@MainActivity)
                }
            }
        }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
