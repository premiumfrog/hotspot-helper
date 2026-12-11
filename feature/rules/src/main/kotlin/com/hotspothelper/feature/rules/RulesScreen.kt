package com.hotspothelper.feature.rules

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.rule.BlockRule
import com.hotspothelper.core.model.rule.RuleKind
import com.hotspothelper.core.model.rule.RuleSchedule
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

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
        val context = LocalContext.current
        AddRuleDialog(onDismiss = { adding = false }) { kind, value, scope, schedule ->
            viewModel.add(kind, value, scope, schedule)
            adding = false
            if (schedule != null) askForExactAlarms(context)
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

// Starting block mode on schedule needs exact alarms, which Android 12+ leaves to the user. Opens that one setting.
private fun askForExactAlarms(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    if (context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(intent) }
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
                    rule.scopeClientIp
                        ?: stringResource(if (rule.kind == RuleKind.DEVICE) R.string.rules_mac_only else R.string.rules_scope_all),
                    rule.hits,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rule.schedule?.let { schedule ->
                Text(scheduleLabel(schedule), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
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
    RuleKind.DEVICE -> stringResource(R.string.rules_kind_device)
}

// Add-rule dialog. Public with start values so the screenshot test can show the schedule fields.
// @param onConfirm (RuleKind, String, String, RuleSchedule?) -> Unit - kind, value, scope or fallback IP, schedule
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddRuleDialog(
    onDismiss: () -> Unit,
    startKind: RuleKind = RuleKind.DOMAIN,
    startScheduled: Boolean = false,
    onConfirm: (RuleKind, String, String, RuleSchedule?) -> Unit,
) {
    var kind by remember { mutableStateOf(startKind) }
    var value by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("") }
    var scheduled by remember { mutableStateOf(startScheduled) }
    var days by remember { mutableStateOf(DEFAULT_DAYS) }
    var from by remember { mutableStateOf(DEFAULT_FROM) }
    var to by remember { mutableStateOf(DEFAULT_TO) }
    val schedule = parseSchedule(days, from, to)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rules_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuleKind.entries.forEach { option ->
                        FilterChip(selected = kind == option, onClick = { kind = option }, label = { Text(kindLabel(option)) })
                    }
                }
                val device = kind == RuleKind.DEVICE
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(MAX_INPUT) },
                    singleLine = true,
                    label = { Text(stringResource(if (device) R.string.rules_value_device else R.string.rules_value)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                )
                OutlinedTextField(
                    value = scope,
                    onValueChange = { scope = it.take(MAX_INPUT) },
                    singleLine = true,
                    label = { Text(stringResource(if (device) R.string.rules_scope_device else R.string.rules_scope)) },
                    placeholder = { if (!device) Text(stringResource(R.string.rules_scope_all)) },
                )
                Row(
                    Modifier.fillMaxWidth().toggleable(scheduled, role = Role.Checkbox) { scheduled = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = scheduled, onCheckedChange = null)
                    Text(stringResource(R.string.rules_schedule), modifier = Modifier.padding(start = 8.dp))
                }
                if (scheduled) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in days,
                                onClick = { days = if (day in days) days - day else days + day },
                                label = { Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault())) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = from,
                            onValueChange = { from = it.take(TIME_INPUT) },
                            singleLine = true,
                            label = { Text(stringResource(R.string.rules_from)) },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = to,
                            onValueChange = { to = it.take(TIME_INPUT) },
                            singleLine = true,
                            label = { Text(stringResource(R.string.rules_to)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        stringResource(R.string.rules_schedule_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(kind, value, scope, schedule.takeIf { scheduled }) },
                enabled = value.isNotBlank() && (!scheduled || schedule != null),
            ) { Text(stringResource(R.string.rules_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.rules_cancel)) } },
    )
}

// "22:00" style times; null when a time is malformed or no day is picked.
private fun parseSchedule(days: Set<DayOfWeek>, from: String, to: String): RuleSchedule? {
    val start = minuteOfDay(from) ?: return null
    val end = minuteOfDay(to) ?: return null
    return if (days.isEmpty()) null else RuleSchedule(days, start, end)
}

private fun minuteOfDay(text: String): Int? {
    val match = TIME.matchEntire(text.trim()) ?: return null
    val (hour, minute) = match.destructured
    return (hour.toInt() * MINUTES_PER_HOUR + minute.toInt()).takeIf { hour.toInt() < HOURS && minute.toInt() < MINUTES_PER_HOUR }
}

// "Weekdays · 22:00–07:00" for the rule row.
@Composable
private fun scheduleLabel(schedule: RuleSchedule): String {
    val days = when (schedule.days) {
        DayOfWeek.entries.toSet() -> stringResource(R.string.rules_every_day)
        DEFAULT_DAYS -> stringResource(R.string.rules_weekdays)
        else -> DayOfWeek.entries.filter {
            it in schedule.days
        }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    }
    return "$days · ${clock(schedule.startMinute)}–${clock(schedule.endMinute)}"
}

private fun clock(minute: Int) = "%02d:%02d".format(Locale.ROOT, minute / MINUTES_PER_HOUR, minute % MINUTES_PER_HOUR)

private val TIME = Regex("(\\d{1,2}):(\\d{2})")
private val DEFAULT_DAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
private const val DEFAULT_FROM = "22:00"
private const val DEFAULT_TO = "07:00"
private const val TIME_INPUT = 5
private const val HOURS = 24
private const val MINUTES_PER_HOUR = 60

private const val MAX_INPUT = 253
