package com.hotspothelper.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.data.event.DeviceUsage

@Composable
fun UsageRoute(viewModel: UsageViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    UsageScreen(state, viewModel::select)
}

// One bar per device, scaled to the largest. Drawn with plain boxes, no chart library.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageScreen(state: UsageUiState, onPeriod: (UsagePeriod) -> Unit, modifier: Modifier = Modifier) {
    val largest = state.devices.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                UsagePeriod.entries.forEachIndexed { index, p ->
                    SegmentedButton(
                        selected = p == state.period,
                        onClick = { onPeriod(p) },
                        shape = SegmentedButtonDefaults.itemShape(index, UsagePeriod.entries.size),
                    ) { Text(stringResource(if (p == UsagePeriod.TODAY) R.string.usage_today else R.string.usage_month)) }
                }
            }
        }
        item {
            Text(
                stringResource(R.string.usage_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!state.loading && state.devices.isEmpty()) {
            item { Text(stringResource(R.string.usage_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.devices, key = { it.mac }) { DeviceBar(it, it.total.toFloat() / largest) }
    }
}

@Composable
private fun DeviceBar(device: DeviceUsage, fraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(device.label ?: device.ip, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
            Text(Format.bytes(device.total), style = MaterialTheme.typography.bodyLarge)
        }
        Box(Modifier.fillMaxWidth().height(BAR_HEIGHT).background(MaterialTheme.colorScheme.surfaceContainerHigh, BAR_SHAPE)) {
            Box(Modifier.fillMaxWidth(fraction).height(BAR_HEIGHT).background(MaterialTheme.colorScheme.primary, BAR_SHAPE))
        }
        Text(
            stringResource(R.string.usage_split, device.mac, Format.bytes(device.bytesUp), Format.bytes(device.bytesDown)),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val BAR_HEIGHT = 12.dp
private val BAR_SHAPE = RoundedCornerShape(6.dp)
