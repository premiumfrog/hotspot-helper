package com.hotspothelper.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.hotspot.HotspotState
import java.util.Locale

@Composable
fun DiagnosticsRoute(viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DiagnosticsScreen(state, onRefresh = viewModel::refresh)
}

@Composable
fun DiagnosticsScreen(state: DiagnosticsUiState, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Panel(stringResource(R.string.diag_hotspot)) {
            when (val hs = state.hotspot) {
                is HotspotState.On -> {
                    Fact(stringResource(R.string.diag_interface), hs.iface.value + if (hs.overridden) " (override)" else "")
                    Fact(stringResource(R.string.diag_subnet), hs.subnet.toString())
                    Fact(stringResource(R.string.diag_ipv6), hs.ipv6Prefixes.joinToString("\n").ifEmpty { "–" })
                }
                HotspotState.Starting -> Text(stringResource(R.string.diag_hotspot_starting))
                else -> Text(stringResource(R.string.diag_hotspot_off))
            }
        }
        Panel(stringResource(R.string.diag_capture)) {
            Fact(stringResource(R.string.diag_kernel_drops), state.stats.droppedByKernel?.toString() ?: "–")
            Fact(
                stringResource(R.string.diag_drop_percent),
                state.stats.dropPercent?.let { String.format(Locale.ROOT, "%.2f %%", it) } ?: "–",
            )
            Fact(stringResource(R.string.diag_backlog), state.stats.parserBacklogDropped.toString())
            Fact(stringResource(R.string.diag_malformed), state.stats.malformedPackets.toString())
        }
        Panel(stringResource(R.string.diag_offload)) {
            val offload = state.offload
            Fact(
                stringResource(R.string.diag_offload_flag),
                when {
                    offload == null -> "…"
                    offload.readError != null -> offload.readError.orEmpty()
                    offload.offloadDisabled == true -> stringResource(R.string.diag_offload_disabled)
                    offload.offloadDisabled == false -> stringResource(R.string.diag_offload_enabled)
                    else -> stringResource(R.string.diag_offload_unset)
                },
            )
            val report = state.flowReport
            if (report == null || report.checkedFlows == 0) {
                Text(stringResource(R.string.diag_flows_none), style = MaterialTheme.typography.bodySmall)
            } else {
                Fact(stringResource(R.string.diag_flows_session), state.flowSessionName.orEmpty())
                Fact(stringResource(R.string.diag_flows_checked), report.checkedFlows.toString())
                Fact(stringResource(R.string.diag_flows_one_way), report.oneDirection.toString())
                Text(
                    stringResource(if (report.offloadSuspected) R.string.diag_offload_suspected else R.string.diag_offload_ok),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (report.offloadSuspected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.diag_refresh)) }
    }
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(150.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
    }
}
