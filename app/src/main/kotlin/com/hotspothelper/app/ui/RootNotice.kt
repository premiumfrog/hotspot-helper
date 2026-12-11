package com.hotspothelper.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hotspothelper.app.R

// First-launch notice: the app only works on a rooted phone. Shown once, until dismissed.
// @param onDismiss () -> Unit - records that the notice was seen
@Composable
fun RootNotice(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.root_notice_title)) },
        text = { Text(stringResource(R.string.root_notice_text)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.root_notice_ok)) } },
    )
}
