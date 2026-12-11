package com.hotspothelper.feature.sessions

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.session.CaptureMode
import com.hotspothelper.data.export.ExportFormat
import com.hotspothelper.data.session.SessionSummary

object SessionsTags {
    const val LIST = "sessions_list"
    const val EMPTY = "sessions_empty"

    fun row(id: Long) = "session_$id"
}

// Callbacks the stateless screen raises.
data class SessionsActions(
    val onRename: (SessionSummary) -> Unit = {},
    val onDelete: (SessionSummary) -> Unit = {},
    val onExport: (SessionSummary, ExportFormat) -> Unit = { _, _ -> },
    val onShare: (SessionSummary) -> Unit = {},
)

private sealed interface Pending {
    data class Rename(val session: SessionSummary) : Pending

    data class Delete(val session: SessionSummary) : Pending
}

@Composable
fun SessionsRoute(viewModel: SessionsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var exporting by remember { mutableStateOf<Pair<Long, ExportFormat>?>(null) }
    val onPicked = { uri: Uri? ->
        exporting?.let { (id, format) -> if (uri != null) viewModel.exportTo(id, uri, format) }
        exporting = null
    }
    // CreateDocument fixes its MIME type, so each format has its own launcher.
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.ZIP.mime), onPicked)
    val savePcap = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.PCAP.mime), onPicked)
    val messages = SessionMessages(
        exported = stringResource(R.string.sessions_exported),
        failed = stringResource(R.string.sessions_export_failed),
        deleteRefused = stringResource(R.string.sessions_delete_refused),
        shareTitle = stringResource(R.string.sessions_share_title),
    )
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SessionsEvent.Share -> {
                    // The URI grant covers this one file only, and only for the app the user picks.
                    val send = Intent(Intent.ACTION_SEND).setType(ExportFormat.ZIP.mime)
                        .putExtra(Intent.EXTRA_STREAM, event.export.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, messages.shareTitle))
                }
                SessionsEvent.Exported -> snackbar.showSnackbar(messages.exported)
                SessionsEvent.ExportFailed -> snackbar.showSnackbar(messages.failed)
                SessionsEvent.DeleteRefused -> snackbar.showSnackbar(messages.deleteRefused)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        SessionsScreen(
            state = state,
            actions = SessionsActions(
                onRename = { pending = Pending.Rename(it) },
                onDelete = { pending = Pending.Delete(it) },
                onExport = { session, format ->
                    exporting = session.id to format
                    val launcher = if (format == ExportFormat.PCAP) savePcap else saveZip
                    launcher.launch(viewModel.suggestedName(session, format))
                },
                onShare = { viewModel.share(it.id) },
            ),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    when (val p = pending) {
        is Pending.Rename -> RenameDialog(p.session, onDismiss = { pending = null }) { name ->
            viewModel.rename(p.session.id, name)
            pending = null
        }
        is Pending.Delete -> ConfirmDeleteDialog(p.session, onDismiss = { pending = null }) {
            viewModel.delete(p.session.id)
            pending = null
        }
        null -> Unit
    }
}

private data class SessionMessages(val exported: String, val failed: String, val deleteRefused: String, val shareTitle: String)

@Composable
fun SessionsScreen(state: SessionsUiState, actions: SessionsActions, modifier: Modifier = Modifier) {
    when {
        state.loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        state.sessions.isEmpty() -> Box(
            modifier.fillMaxSize().padding(32.dp).testTag(SessionsTags.EMPTY),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.sessions_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(
            modifier.fillMaxSize().testTag(SessionsTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.sessions, key = { it.id }) { session -> SessionCard(session, actions) }
        }
    }
}

@Composable
private fun SessionCard(session: SessionSummary, actions: SessionsActions) {
    Card(Modifier.fillMaxWidth().testTag(SessionsTags.row(session.id))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(session.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ModeBadge(session)
            }
            Text(
                SessionFormat.dateRange(session),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                pluralStringResource(
                    R.plurals.sessions_summary,
                    session.clientCount,
                    session.clientCount,
                    SessionFormat.count(session.packets),
                    SessionFormat.bytes(session.sizeBytes),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("${session.iface} · ${session.subnet}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            session.stopReason?.let {
                Text(
                    SessionFormat.reason(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ExportButton(session, actions)
                TextButton(onClick = {
                    actions.onShare(session)
                }, enabled = !session.isRunning) { Text(stringResource(R.string.sessions_share)) }
                TextButton(onClick = { actions.onRename(session) }) { Text(stringResource(R.string.sessions_rename)) }
                TextButton(onClick = {
                    actions.onDelete(session)
                }, enabled = !session.isRunning) { Text(stringResource(R.string.sessions_delete)) }
            }
        }
    }
}

// Export opens a menu: the zip with events, or one .pcap for Wireshark.
@Composable
private fun ExportButton(session: SessionSummary, actions: SessionsActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = !session.isRunning) { Text(stringResource(R.string.sessions_export)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.sessions_export_zip)) }, onClick = {
                open = false
                actions.onExport(session, ExportFormat.ZIP)
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.sessions_export_pcap)) }, onClick = {
                open = false
                actions.onExport(session, ExportFormat.PCAP)
            })
        }
    }
}

@Composable
private fun ModeBadge(session: SessionSummary) {
    val text = when {
        session.isRunning -> stringResource(R.string.sessions_running)
        session.mode == CaptureMode.BLOCKING -> stringResource(R.string.sessions_mode_blocking)
        else -> stringResource(R.string.sessions_mode_passive)
    }
    val color = if (session.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}

@Composable
private fun RenameDialog(session: SessionSummary, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(session.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME) },
                singleLine = true,
                placeholder = { Text(session.displayName) },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(name) }) { Text(stringResource(R.string.sessions_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sessions_cancel)) } },
    )
}

@Composable
private fun ConfirmDeleteDialog(session: SessionSummary, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_delete_title, session.displayName)) },
        text = { Text(stringResource(R.string.sessions_delete_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.sessions_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sessions_cancel)) } },
    )
}

private const val MAX_NAME = 60
