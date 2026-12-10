package com.hotspothelper.feature.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.event.DnsTypes
import com.hotspothelper.core.model.event.EventType
import com.hotspothelper.data.event.EventDetail

@Composable
fun EventDetailRoute(viewModel: EventDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val messages = mapOf(
        BlockOutcome.ADDED to stringResource(R.string.detail_block_added),
        BlockOutcome.ALREADY_BLOCKED to stringResource(R.string.detail_block_duplicate),
        BlockOutcome.INVALID to stringResource(R.string.detail_block_invalid),
    )
    LaunchedEffect(state.blockOutcome) {
        state.blockOutcome?.let { outcome ->
            snackbar.showSnackbar(messages.getValue(outcome))
            viewModel.outcomeShown()
        }
    }
    Box(Modifier.fillMaxSize()) {
        EventDetailScreen(state, onAddToBlocklist = viewModel::addToBlocklist)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

// Fields first, then the raw packet. Text is selectable and copyable; network text is shown, never interpreted.
@Composable
fun EventDetailScreen(state: EventDetailUiState, onAddToBlocklist: () -> Unit, modifier: Modifier = Modifier) {
    val detail = state.detail
    if (state.loading) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (detail == null) {
        Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.detail_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val clipboard = LocalClipboardManager.current
    val fields = fieldsOf(detail)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TypeTag(typeOf(detail))
            Text(
                fields.firstOrNull()?.second.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fields.forEach { (label, value) -> Field(label, value) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                clipboard.setText(AnnotatedString(fields.joinToString("\n") { "${it.first}: ${it.second}" } + "\n\n" + state.hex.orEmpty()))
            }) { Text(stringResource(R.string.detail_copy)) }
            if (state.blockableName != null) {
                Button(onClick = onAddToBlocklist) { Text(stringResource(R.string.detail_block)) }
            }
        }
        Text(stringResource(R.string.detail_raw), style = MaterialTheme.typography.titleSmall)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)) {
            SelectionContainer {
                Text(
                    state.hex ?: stringResource(R.string.detail_raw_missing),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(12.dp).horizontalScroll(rememberScrollState()),
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
    }
}

private fun typeOf(detail: EventDetail) = when (detail) {
    is EventDetail.Dns -> EventType.DNS
    is EventDetail.Http -> EventType.HTTP
    is EventDetail.Tls -> EventType.TLS
}

// Label and value pairs in reading order; the first is the headline.
internal fun fieldsOf(detail: EventDetail): List<Pair<String, String>> = when (detail) {
    is EventDetail.Dns -> with(detail.event) {
        listOf(
            "Name" to qname,
            "Type" to DnsTypes.name(qtype),
            "Result" to (rcode?.let(DnsTypes::rcodeName) ?: "no response"),
            "Answers" to answers.joinToString("\n").ifEmpty { "–" },
            "Latency" to (latencyMs?.let { "$it ms" } ?: "–"),
            "Blocked" to if (blocked) "yes" else "no",
            "Client" to clientIp,
            "Server" to "$serverIp (${transport.name})",
            "Time" to formatTime(tsMicros),
        )
    }
    is EventDetail.Http -> with(detail.event) {
        listOf(
            "Request" to "$method ${host.orEmpty()}$path",
            "Status" to (status?.toString() ?: "no response"),
            "Content type" to (contentType ?: "–"),
            "Client" to clientIp,
            "Server" to "$serverIp:$port",
            "Time" to formatTime(tsMicros),
        ) + reqHeaders.map { "> ${it.name}" to it.value } + respHeaders.map { "< ${it.name}" to it.value } +
            listOfNotNull(bodyPreview?.let { "Body preview" to it })
    }
    is EventDetail.Tls -> with(detail.event) {
        listOf(
            "Server name" to (sni ?: "(none)"),
            "ALPN" to alpn.joinToString(", ").ifEmpty { "–" },
            "Version" to tlsVersion,
            "Client" to clientIp,
            "Server" to "$serverIp:$port",
            "Time" to formatTime(tsMicros),
        )
    }
}
