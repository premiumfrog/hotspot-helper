package com.hotspothelper.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.outlined.WifiTetheringOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.event.ClientRecord
import com.hotspothelper.core.model.hotspot.HotspotState
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.core.model.session.SessionState
import java.util.Locale

// Test tags shared with the UI tests.
object DashboardTags {
    const val STATUS = "dashboard_status"
    const val START_PASSIVE = "dashboard_start_passive"
    const val START_BLOCKING = "dashboard_start_blocking"
    const val STOP = "dashboard_stop"
    const val ERROR = "dashboard_error"
}

// Callbacks the Dashboard raises; the route wires them to the ViewModel and navigation.
data class DashboardActions(
    val onStart: (CaptureMode) -> Unit = {},
    val onStop: () -> Unit = {},
    val onDismissError: () -> Unit = {},
    val onOpenSetup: () -> Unit = {},
    val onOpenUsage: () -> Unit = {},
)

@Composable
fun DashboardRoute(onOpenSetup: () -> Unit, onOpenUsage: () -> Unit, viewModel: DashboardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DashboardScreen(
        state = state,
        actions = DashboardActions(viewModel::start, viewModel::stop, viewModel::dismissError, onOpenSetup, onOpenUsage),
    )
}

// Stateless so previews, UI tests and screenshots render it from plain data.
@Composable
fun DashboardScreen(state: DashboardUiState, actions: DashboardActions, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(state) }
        (state.session as? SessionState.Error)?.let { error -> item { ErrorCard(error.reason, actions.onDismissError) } }
        item { Controls(state, actions) }
        item { StatsRow(state) }
        item {
            Text(
                stringResource(R.string.dashboard_clients_title, state.clients.size),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (state.clients.isEmpty()) {
            item {
                Text(
                    stringResource(if (state.isRunning) R.string.dashboard_clients_waiting else R.string.dashboard_clients_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.clients, key = { it.ip + it.mac }) { ClientRow(it) }
        }
        item {
            Row {
                TextButton(onClick = actions.onOpenUsage) { Text(stringResource(R.string.dashboard_data_use)) }
                TextButton(onClick = actions.onOpenSetup) { Text(stringResource(R.string.dashboard_check_setup)) }
            }
        }
    }
}

@Composable
private fun StatusCard(state: DashboardUiState) {
    val session = state.session
    val title = when (session) {
        SessionState.Idle, is SessionState.Error -> stringResource(R.string.dashboard_status_idle)
        is SessionState.Starting -> stringResource(R.string.dashboard_status_starting)
        is SessionState.Capturing -> stringResource(
            if (session.mode == CaptureMode.BLOCKING) R.string.dashboard_status_blocking else R.string.dashboard_status_watching,
            session.iface,
        )
        is SessionState.Stopping -> stringResource(R.string.dashboard_status_stopping)
    }
    val hotspot = state.hotspot
    Card(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTags.STATUS),
        colors = CardDefaults.cardColors(
            containerColor = if (state.isRunning) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (session is SessionState.Starting || session is SessionState.Stopping) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (hotspot is HotspotState.On) Icons.Outlined.WifiTethering else Icons.Outlined.WifiTetheringOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    when (hotspot) {
                        is HotspotState.On -> stringResource(R.string.dashboard_hotspot_on, hotspot.iface.value, hotspot.subnet.toString())
                        HotspotState.Starting -> stringResource(R.string.dashboard_hotspot_starting)
                        HotspotState.Off -> stringResource(R.string.dashboard_hotspot_off)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
            if (session is SessionState.Capturing) {
                Text(
                    stringResource(R.string.dashboard_elapsed, Format.duration(state.nowMillis - session.startedAtMillis)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(reason: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(DashboardTags.ERROR),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(reason, color = MaterialTheme.colorScheme.onErrorContainer)
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.dashboard_dismiss)) }
            }
        }
    }
}

@Composable
private fun Controls(state: DashboardUiState, actions: DashboardActions) {
    if (state.isRunning) {
        Button(
            onClick = actions.onStop,
            modifier = Modifier.fillMaxWidth().testTag(DashboardTags.STOP),
            enabled = state.session is SessionState.Capturing || state.session is SessionState.Starting,
        ) { Text(stringResource(R.string.dashboard_stop)) }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(
            onClick = { actions.onStart(CaptureMode.PASSIVE) },
            enabled = state.canStart,
            modifier = Modifier.weight(1f).testTag(DashboardTags.START_PASSIVE),
        ) {
            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.dashboard_start_passive))
        }
        OutlinedButton(
            onClick = { actions.onStart(CaptureMode.BLOCKING) },
            enabled = state.canStart,
            modifier = Modifier.weight(1f).testTag(DashboardTags.START_BLOCKING),
        ) {
            Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.dashboard_start_blocking))
        }
    }
}

@Composable
private fun StatsRow(state: DashboardUiState) {
    val stats = state.stats
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat(stringResource(R.string.dashboard_stat_packets), Format.count(stats.packets), Modifier.weight(1f))
        Stat(stringResource(R.string.dashboard_stat_data), Format.bytes(stats.bytes), Modifier.weight(1f))
        Stat(
            stringResource(R.string.dashboard_stat_dropped),
            stats.dropPercent?.let { String.format(Locale.getDefault(), "%.1f%%", it) } ?: "–",
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ClientRow(client: ClientRecord) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(client.label ?: client.ip, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
            Text(
                if (client.label != null) "${client.ip} · ${client.mac}" else client.mac,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
