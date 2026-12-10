package com.hotspothelper.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.port.CheckResult

@Composable
fun SetupRoute(onContinue: () -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SetupScreen(state, onRecheck = viewModel::recheck, onContinue = onContinue)
}

// Explains what the app needs and shows each check with what to do when it fails.
@Composable
fun SetupScreen(state: SetupUiState, onRecheck: () -> Unit, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.setup_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val report = state.report
        if (report == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.setup_checking))
            }
        } else {
            CheckCard(stringResource(R.string.setup_check_root), report.privilegedShell)
            CheckCard(stringResource(R.string.setup_check_tcpdump), report.tcpdump)
            CheckCard(stringResource(R.string.setup_check_hotspot), report.hotspot)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRecheck, enabled = !state.checking) { Text(stringResource(R.string.setup_recheck)) }
            Button(onClick = onContinue) {
                Text(stringResource(if (report?.canCapture == true) R.string.setup_continue else R.string.setup_continue_anyway))
            }
        }
    }
}

@Composable
private fun CheckCard(title: String, result: CheckResult) {
    val ok = result is CheckResult.Ok
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                when (result) {
                    is CheckResult.Ok -> Text(result.detail, style = MaterialTheme.typography.bodyMedium)
                    is CheckResult.Failed -> {
                        Text(result.message, style = MaterialTheme.typography.bodyMedium)
                        Text(result.remedy, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
