package com.recall.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.recall.app.data.DeleteResult
import com.recall.app.ui.theme.sheetBorder

@Composable
fun DeleteConfirmDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    consequence: String? = null
) {
    AlertDialog(
        modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
        onDismissRequest = onDismiss,
        title = { Text("Delete “$name”?") },
        text = { Text(listOfNotNull(consequence, "This cannot be undone.").joinToString(" ")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun DeleteBlockedDialog(blocked: DeleteResult.Blocked, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
        onDismissRequest = onDismiss,
        title = { Text("Delete blocked") },
        text = {
            Text(
                "Items still linked here: ${blocked.activeRefs} active, " +
                    "${blocked.archivedRefs} archived. Delete them first."
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}
