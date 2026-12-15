package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * A dialog's button row with Delete on the far left, away from the other buttons ([content], on the right).
 * Use it as an AlertDialog's only button slot.
 */
@Composable
fun DialogButtonRow(onDelete: (() -> Unit)?, deleteLabel: String = "Delete", content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onDelete != null) {
            TextButton(onClick = onDelete) { Text(deleteLabel, color = MaterialTheme.colorScheme.error) }
        }
        Spacer(Modifier.weight(1f))
        content()
    }
}

/** "Delete …?" confirmation: Delete on the left, Cancel on the right. */
@Composable
fun ConfirmDeleteDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit, deleteLabel: String = "Delete") {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            DialogButtonRow(onDelete = onConfirm, deleteLabel = deleteLabel) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
