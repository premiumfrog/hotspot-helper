package com.hotspothelper.feature.rules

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.rule.BlockRule
import com.hotspothelper.core.model.rule.RuleKind

object RulesTags {
    const val ADD = "rules_add"
    const val IMPORT = "rules_import"
    const val CLEAR = "rules_clear"
    const val EMPTY = "rules_empty"

    fun toggle(id: Long) = "rule_toggle_$id"
}

data class RulesActions(
    val onAdd: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onToggle: (BlockRule, Boolean) -> Unit = { _, _ -> },
    val onDelete: (BlockRule) -> Unit = {},
)

@Composable
fun RulesRoute(viewModel: RulesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    var adding by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importHosts(uri)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                RulesEvent.Added -> resources.getString(R.string.rules_added)
                RulesEvent.Duplicate -> resources.getString(R.string.rules_duplicate)
                is RulesEvent.Invalid -> event.message
                is RulesEvent.Imported -> resources.getString(
                    R.string.rules_imported,
                    event.result.added,
                    event.result.duplicates,
                    event.result.invalidLines,
                ) + if (event.result.truncated) resources.getString(R.string.rules_import_truncated) else ""
                RulesEvent.ImportFailed -> resources.getString(R.string.rules_import_failed)
            }
            snackbar.showSnackbar(message)
        }
    }
    Box(Modifier.fillMaxSize()) {
        RulesScreen(
            state = state,
            actions = RulesActions(
                onAdd = { adding = true },
                onImport = { openDocument.launch(arrayOf("text/plain", "application/octet-stream")) },
                onClear = { clearing = true },
                onToggle = { rule, on -> viewModel.setEnabled(rule.id, on) },
                onDelete = { viewModel.delete(it.id) },
            ),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (adding) {
        AddRuleDialog(onDismiss = { adding = false }) { kind, value, scope ->
            viewModel.add(kind, value, scope)
            adding = false
        }
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text(stringResource(R.string.rules_clear_title)) },
            text = { Text(stringResource(R.string.rules_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clear()
                    clearing = false
                }) { Text(stringResource(R.string.rules_clear)) }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.rules_cancel)) } },
        )
    }
}

@Composable
fun RulesScreen(state: RulesUiState, actions: RulesActions, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.rules_count, state.enabledCount, state.rules.size),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = actions.onImport, modifier = Modifier.testTag(RulesTags.IMPORT)) {
                    Text(stringResource(R.string.rules_import))
                }
                TextButton(onClick = actions.onClear, enabled = state.rules.isNotEmpty(), modifier = Modifier.testTag(RulesTags.CLEAR)) {
                    Text(stringResource(R.string.rules_clear))
                }
            }
            HorizontalDivider()
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.rules.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(32.dp).testTag(RulesTags.EMPTY),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.rules_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(state.rules, key = { it.id }) { rule ->
                        RuleRow(rule, actions)
                        HorizontalDivider()
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = actions.onAdd,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag(RulesTags.ADD),
        ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.rules_add)) }
    }
}

@Composable
private fun RuleRow(rule: BlockRule, actions: RulesActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.value, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
            Text(
                stringResource(
                    R.string.rules_row_detail,
                    kindLabel(rule.kind),
                    rule.scopeClientIp ?: stringResource(R.string.rules_scope_all),
                    rule.hits,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = rule.enabled,
            onCheckedChange = { actions.onToggle(rule, it) },
            modifier = Modifier.testTag(RulesTags.toggle(rule.id)),
        )
        IconButton(onClick = { actions.onDelete(rule) }) {
            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.rules_delete))
        }
    }
}

@Composable
private fun kindLabel(kind: RuleKind): String = when (kind) {
    RuleKind.DOMAIN -> stringResource(R.string.rules_kind_domain)
    RuleKind.SUFFIX -> stringResource(R.string.rules_kind_suffix)
    RuleKind.IP -> stringResource(R.string.rules_kind_ip)
    RuleKind.CIDR -> stringResource(R.string.rules_kind_cidr)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddRuleDialog(onDismiss: () -> Unit, onConfirm: (RuleKind, String, String) -> Unit) {
    var kind by remember { mutableStateOf(RuleKind.DOMAIN) }
    var value by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rules_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    RuleKind.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = kind == option,
                            onClick = { kind = option },
                            shape = SegmentedButtonDefaults.itemShape(index, RuleKind.entries.size),
                        ) { Text(kindLabel(option), maxLines = 1) }
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(MAX_INPUT) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.rules_value)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                )
                OutlinedTextField(
                    value = scope,
                    onValueChange = { scope = it.take(MAX_INPUT) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.rules_scope)) },
                    placeholder = { Text(stringResource(R.string.rules_scope_all)) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(kind, value, scope)
            }, enabled = value.isNotBlank()) { Text(stringResource(R.string.rules_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.rules_cancel)) } },
    )
}

private const val MAX_INPUT = 253
