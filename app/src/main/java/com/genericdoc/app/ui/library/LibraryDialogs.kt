package com.genericdoc.app.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.ui.components.SegmentedOptionRow

@Composable
internal fun LibraryDialogsOverlay(
    pendingDeleteDocs: List<DocumentListItem>,
    pendingRenameDoc: DocumentListItem?,
    renameInput: String,
    onRenameInputChange: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmRename: () -> Unit,
    onCancelRename: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = pendingDeleteDocs.isNotEmpty(),
        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier
    ) {
        InAppConfirmDeleteOverlay(
            count = pendingDeleteDocs.size,
            onConfirm = onConfirmDelete,
            onCancel = onCancelDelete
        )
    }

    AnimatedVisibility(
        visible = pendingRenameDoc != null,
        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier
    ) {
        InAppRenameOverlay(
            currentTitle = renameInput,
            onValueChange = onRenameInputChange,
            onConfirm = onConfirmRename,
            onCancel = onCancelRename
        )
    }
}

@Composable
internal fun AppModePickerDialog(
    appMode: AppOperationMode,
    onSelectMode: (AppOperationMode) -> Unit,
    onDismiss: () -> Unit
) {
    val modeLabels = AppOperationMode.entries.associateWith { stringResource(it.labelRes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_mode_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SegmentedOptionRow(
                    options = AppOperationMode.entries,
                    selectedOption = appMode,
                    labelFor = { modeLabels.getValue(it) },
                    onSelect = onSelectMode,
                    modifier = Modifier.testTag("library_app_mode_row")
                )
                Text(
                    text = stringResource(
                        if (appMode == AppOperationMode.OFFLINE) {
                            R.string.app_mode_offline_desc
                        } else {
                            R.string.app_mode_online_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("app_mode_dialog_close")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun InAppConfirmDeleteOverlay(
    count: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(stringResource(R.string.library_confirm_delete_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.library_confirm_delete_body, count), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White),
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun InAppRenameOverlay(
    currentTitle: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(stringResource(R.string.library_rename_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                OutlinedTextField(
                    value = currentTitle,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(R.string.library_rename_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                    Button(onClick = onConfirm, modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}
