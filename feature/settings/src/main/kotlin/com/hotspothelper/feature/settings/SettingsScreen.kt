package com.hotspothelper.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hotspothelper.core.model.settings.AppSettings
import com.hotspothelper.core.model.settings.BlockedResponse
import com.hotspothelper.core.model.settings.OffloadHandling
import com.hotspothelper.core.model.settings.SnaplenMode
import com.hotspothelper.core.model.settings.ThemeChoice

object SettingsTags {
    const val DIAGNOSTICS = "settings_diagnostics"

    const val NEW_DEVICE_ALERTS = "settings_new_device_alerts"

    const val WATCHER = "settings_watcher"

    fun theme(choice: ThemeChoice) = "theme_${choice.name.lowercase()}"

    fun row(key: SettingKey) = "setting_${key.name.lowercase()}"
}

// Every editable setting; the dialog shown depends on the key.
enum class SettingKey { INTERFACE, SNAPLEN, ROTATION, STORAGE, DAYS, UPSTREAM, OFFLOAD, BLOCKED_RESPONSE }

@Composable
fun SettingsRoute(onOpenDiagnostics: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<SettingKey?>(null) }
    LaunchedEffect(viewModel) { viewModel.errors.collect { snackbar.showSnackbar(it) } }
    Box(Modifier.fillMaxSize()) {
        SettingsScreen(
            settings,
            onEdit = { editing = it },
            onOpenDiagnostics = onOpenDiagnostics,
            onTheme = viewModel::setTheme,
            onNewDeviceAlerts = viewModel::setNewDeviceAlerts,
            onWatcher = viewModel::setAlwaysOnWatcher,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    editing?.let { key -> SettingDialog(key, settings, viewModel, onDismiss = { editing = null }) }
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onEdit: (SettingKey) -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    onTheme: (ThemeChoice) -> Unit = {},
    onNewDeviceAlerts: (Boolean) -> Unit = {},
    onWatcher: (Boolean) -> Unit = {},
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // First: it is the setting people change most, and the change shows at once.
        Section(stringResource(R.string.settings_theme))
        ThemeChoice.entries.forEach { choice ->
            Row(
                Modifier.fillMaxWidth()
                    .selectable(selected = choice == settings.theme, role = Role.RadioButton) { onTheme(choice) }
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag(SettingsTags.theme(choice)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = choice == settings.theme, onClick = null)
                Text(themeLabel(choice), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Section(stringResource(R.string.settings_alerts))
        SwitchRow(
            settings.newDeviceAlerts,
            stringResource(R.string.settings_new_device_alerts),
            stringResource(R.string.settings_new_device_alerts_hint),
            onNewDeviceAlerts,
            SettingsTags.NEW_DEVICE_ALERTS,
        )
        SwitchRow(
            settings.alwaysOnWatcher,
            stringResource(R.string.settings_watcher),
            stringResource(R.string.settings_watcher_hint),
            onWatcher,
            SettingsTags.WATCHER,
        )
        Section(stringResource(R.string.settings_capture))
        SettingRow(
            SettingKey.INTERFACE,
            stringResource(R.string.settings_interface),
            settings.interfaceOverride ?: stringResource(R.string.settings_auto),
            onEdit,
        )
        SettingRow(SettingKey.SNAPLEN, stringResource(R.string.settings_snaplen), snaplenLabel(settings.snaplen), onEdit)
        SettingRow(
            SettingKey.ROTATION,
            stringResource(R.string.settings_rotation),
            stringResource(R.string.settings_mb, settings.rotationSizeMb),
            onEdit,
        )
        Section(stringResource(R.string.settings_storage))
        SettingRow(
            SettingKey.STORAGE,
            stringResource(R.string.settings_storage_limit),
            stringResource(R.string.settings_mb, settings.retentionTotalMb),
            onEdit,
        )
        SettingRow(
            SettingKey.DAYS,
            stringResource(R.string.settings_days),
            stringResource(R.string.settings_days_value, settings.retentionDays),
            onEdit,
        )
        Section(stringResource(R.string.settings_blocking))
        SettingRow(
            SettingKey.UPSTREAM,
            stringResource(R.string.settings_upstream),
            settings.upstreamDns.joinToString(", ").ifEmpty { stringResource(R.string.settings_upstream_system) },
            onEdit,
        )
        SettingRow(
            SettingKey.BLOCKED_RESPONSE,
            stringResource(R.string.settings_blocked_response),
            blockedLabel(settings.blockedResponse),
            onEdit,
        )
        SettingRow(SettingKey.OFFLOAD, stringResource(R.string.settings_offload), offloadLabel(settings.offloadHandling), onEdit)
        Section(stringResource(R.string.settings_about))
        Text(
            stringResource(R.string.settings_diagnostics),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDiagnostics).padding(16.dp).testTag(SettingsTags.DIAGNOSTICS),
        )
        Text(
            stringResource(R.string.settings_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider()
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingRow(key: SettingKey, title: String, value: String, onEdit: (SettingKey) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onEdit(key) }.padding(horizontal = 16.dp, vertical = 12.dp).testTag(SettingsTags.row(key))) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun themeLabel(choice: ThemeChoice) = when (choice) {
    ThemeChoice.SYSTEM -> stringResource(R.string.settings_theme_system)
    ThemeChoice.DARK -> stringResource(R.string.settings_theme_dark)
    ThemeChoice.LIGHT -> stringResource(R.string.settings_theme_light)
    ThemeChoice.BLACK -> stringResource(R.string.settings_theme_black)
    ThemeChoice.RED_LIGHT -> stringResource(R.string.settings_theme_red)
}

@Composable
private fun snaplenLabel(mode: SnaplenMode) = when (mode) {
    SnaplenMode.FULL -> stringResource(R.string.settings_snaplen_full)
    SnaplenMode.HEADERS -> stringResource(R.string.settings_snaplen_headers)
}

@Composable
private fun blockedLabel(response: BlockedResponse) = when (response) {
    BlockedResponse.ZERO_ADDRESS -> stringResource(R.string.settings_blocked_zero)
    BlockedResponse.NXDOMAIN -> stringResource(R.string.settings_blocked_nxdomain)
}

@Composable
private fun offloadLabel(handling: OffloadHandling) = when (handling) {
    OffloadHandling.DISABLE_DURING_BLOCK_MODE -> stringResource(R.string.settings_offload_disable)
    OffloadHandling.LEAVE_UNCHANGED -> stringResource(R.string.settings_offload_leave)
}

@Composable
private fun SettingDialog(key: SettingKey, settings: AppSettings, viewModel: SettingsViewModel, onDismiss: () -> Unit) {
    when (key) {
        SettingKey.INTERFACE -> TextDialog(
            R.string.settings_interface,
            settings.interfaceOverride.orEmpty(),
            R.string.settings_interface_hint,
            onDismiss,
        ) {
            viewModel.setInterfaceOverride(it)
        }
        SettingKey.ROTATION -> TextDialog(
            R.string.settings_rotation,
            settings.rotationSizeMb.toString(),
            R.string.settings_rotation_hint,
            onDismiss,
            numeric = true,
        ) {
            viewModel.setRotationMb(it)
        }
        SettingKey.STORAGE -> TextDialog(
            R.string.settings_storage_limit,
            settings.retentionTotalMb.toString(),
            R.string.settings_storage_hint,
            onDismiss,
            numeric = true,
        ) {
            viewModel.setRetentionTotalMb(it)
        }
        SettingKey.DAYS -> TextDialog(
            R.string.settings_days,
            settings.retentionDays.toString(),
            R.string.settings_days_hint,
            onDismiss,
            numeric = true,
        ) {
            viewModel.setRetentionDays(it)
        }
        SettingKey.UPSTREAM -> TextDialog(
            R.string.settings_upstream,
            settings.upstreamDns.joinToString(", "),
            R.string.settings_upstream_hint,
            onDismiss,
        ) {
            viewModel.setUpstreamDns(it)
        }
        SettingKey.SNAPLEN -> ChoiceDialog(R.string.settings_snaplen, SnaplenMode.entries, settings.snaplen, {
            snaplenLabel(it)
        }, onDismiss) {
            viewModel.setSnaplen(it)
        }
        SettingKey.BLOCKED_RESPONSE ->
            ChoiceDialog(R.string.settings_blocked_response, BlockedResponse.entries, settings.blockedResponse, {
                blockedLabel(it)
            }, onDismiss) {
                viewModel.setBlockedResponse(it)
            }
        SettingKey.OFFLOAD -> ChoiceDialog(R.string.settings_offload, OffloadHandling.entries, settings.offloadHandling, {
            offloadLabel(it)
        }, onDismiss) {
            viewModel.setOffloadHandling(it)
        }
    }
}

@Composable
private fun TextDialog(
    title: Int,
    initial: String,
    hint: Int,
    onDismiss: () -> Unit,
    numeric: Boolean = false,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(MAX_INPUT) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
                )
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text)
                onDismiss()
            }) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: Int,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = option == selected, role = Role.RadioButton) {
                            onPick(option)
                            onDismiss()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Text(label(option), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private const val MAX_INPUT = 200

@Composable
private fun SwitchRow(checked: Boolean, title: String, hint: String, onChange: (Boolean) -> Unit, tag: String) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
