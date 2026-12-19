package com.genericdoc.app.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.online.UpdatePure
import com.genericdoc.app.ui.scan.UpdateUiState

@Composable
internal fun DiscardEditForFreshScanDialog(
    onConfirmDiscard: () -> Unit,
    onKeepEditing: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.scan_start_discard_edit_title)) },
        text = { Text(stringResource(R.string.scan_start_discard_edit_body)) },
        confirmButton = {
            Button(onClick = onConfirmDiscard) {
                Text(stringResource(R.string.action_discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) {
                Text(stringResource(R.string.action_keep_editing))
            }
        }
    )
}

@Composable
internal fun FirstLaunchModeDialog(
    onSelectOffline: () -> Unit,
    onSelectOnline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.testTag("first_launch_mode_dialog"),
        title = { Text(stringResource(R.string.first_launch_mode_title)) },
        text = {
            Text(
                text = stringResource(R.string.first_launch_mode_body),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onSelectOffline,
                modifier = Modifier.testTag("first_launch_mode_offline_button")
            ) {
                Text(stringResource(R.string.first_launch_mode_offline_btn))
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onSelectOnline,
                modifier = Modifier.testTag("first_launch_mode_online_button")
            ) {
                Text(stringResource(R.string.first_launch_mode_online_btn))
            }
        }
    )
}

@Composable
internal fun UpdateAvailableDialog(
    update: UpdateCheckOutcome.UpdateAvailable,
    updateState: UpdateUiState,
    onDownloadApk: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallPendingApk: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_available_title, update.release.tagName)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val plainNotes = UpdatePure.markdownNotesToPlainText(update.release.notes)
                if (plainNotes.isNotBlank()) {
                    Text(plainNotes, style = MaterialTheme.typography.bodyMedium)
                }
                if (update.compatibleApkAvailable && update.asset != null) {
                    Text(
                        stringResource(R.string.update_available_file, update.asset.name),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    update.expectedSha256?.let { sha ->
                        Text(
                            stringResource(R.string.update_available_sha256, sha),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (updateState.isDownloading) {
                        val progress = updateState.downloadProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().testTag("update_download_progress")
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().testTag("update_download_progress")
                            )
                        }
                    }
                    updateState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Text(
                        stringResource(R.string.update_no_compatible_apk),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            UpdateDialogConfirmButton(
                update = update,
                updateState = updateState,
                onDownloadApk = onDownloadApk,
                onCancelDownload = onCancelDownload,
                onInstallPendingApk = onInstallPendingApk,
                onOpenInstallSettings = onOpenInstallSettings,
                onOpenUrl = onOpenUrl
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("update_dismiss_button")) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun UpdateDialogConfirmButton(
    update: UpdateCheckOutcome.UpdateAvailable,
    updateState: UpdateUiState,
    onDownloadApk: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallPendingApk: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    when {
        updateState.isDownloading -> OutlinedButton(
            onClick = onCancelDownload,
            modifier = Modifier.testTag("update_download_cancel_button")
        ) { Text(stringResource(R.string.pdf_tools_cancel)) }
        updateState.awaitingInstallPermission -> Button(
            onClick = onOpenInstallSettings,
            modifier = Modifier.testTag("update_open_install_settings_button")
        ) { Text(stringResource(R.string.update_open_install_settings_action)) }
        updateState.pendingInstallApkPath != null -> Button(
            onClick = onInstallPendingApk,
            modifier = Modifier.testTag("update_install_apk_button")
        ) { Text(stringResource(R.string.update_install_action)) }
        update.compatibleApkAvailable && update.asset != null -> Button(
            onClick = onDownloadApk,
            modifier = Modifier.testTag("update_download_button")
        ) { Text(stringResource(R.string.update_download_install_action)) }
        else -> Button(
            onClick = { onOpenUrl(update.release.htmlUrl) },
            modifier = Modifier.testTag("update_open_releases_button")
        ) { Text(stringResource(R.string.update_open_releases_action)) }
    }
}
