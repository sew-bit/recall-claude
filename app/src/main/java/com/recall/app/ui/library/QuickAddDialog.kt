package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.recall.app.ui.Labels
import com.recall.app.ui.theme.sheetBorder

/** Enter saves the line as a Quick reading and keeps typing; Add saves the rest and closes. */
@Composable
fun QuickAddDialog(
    viewModel: QuickAddViewModel,
    systemId: String?,
    onDismiss: () -> Unit,
    /** Opens the full Add screen, for a topic that is not a quick reading. */
    onFullForm: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val systems by viewModel.systems.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { } // the field must be attached first
        focus.requestFocus()
    }

    val target = systems.firstOrNull { it.id == systemId }?.name ?: LibraryIndex.UNTAGGED

    AlertDialog(
        modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
        onDismissRequest = onDismiss,
        title = { Text("Quick add", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { value ->
                        val input = splitQuickInput(value)
                        if (input.lines.isNotEmpty()) viewModel.add(input.lines, systemId)
                        text = input.rest
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    placeholder = { Text("Short reading, then Enter") },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Text(
                    text = "${Labels.QUICK} reading · ${Labels.STARTED} · $target" +
                        if (state.added > 0) " · Added ${state.added}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onFullForm) { Text("Add a full topic instead") }
                if (state.error != null) {
                    Text("Could not save. Close and try again.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.add(listOf(text), systemId)
                    onDismiss()
                },
                enabled = text.isNotBlank()
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
