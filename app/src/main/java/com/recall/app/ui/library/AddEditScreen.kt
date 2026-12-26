package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.recall.app.data.InvalidReason
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder
import kotlinx.coroutines.Dispatchers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditScreen(viewModel: LibraryViewModel, onFinished: () -> Unit) {
    // Immediate dispatch keeps the text cursor stable while typing.
    val form by viewModel.form.collectAsState(Dispatchers.Main.immediate)
    val draft = form.draft
    var newSystemName by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(form.finished) {
        if (form.finished) onFinished()
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = draft.title,
                onValueChange = { viewModel.updateDraft(draft.copy(title = it)) },
                modifier = Modifier.fillMaxWidth(),
                enabled = form.loaded,
                label = { Text("Title") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )

            val parentTitle = form.parentTitle
            if (parentTitle != null) {
                Text(
                    text = "Subtopic of $parentTitle · same system as its parent",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                SystemPicker(
                    selected = form.systems.firstOrNull { it.id == draft.systemId }?.name,
                    options = listOf<Pair<String?, String>>(null to LibraryIndex.UNTAGGED) +
                        form.systems.map { it.id to it.name },
                    onSelect = { viewModel.updateDraft(draft.copy(systemId = it)) }
                )

                val name = newSystemName
                if (name == null) {
                    TextButton(onClick = { newSystemName = "" }) { Text("New system") }
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { newSystemName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("New system name") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                viewModel.createSystemInline(name)
                                newSystemName = null
                            },
                            enabled = name.isNotBlank()
                        ) { Text("Add system") }
                        TextButton(onClick = { newSystemName = null }) { Text("Cancel") }
                    }
                }
            }

            if (form.canBeQuick) {
                FilterChip(
                    selected = draft.isQuick,
                    onClick = { viewModel.updateDraft(draft.copy(isQuick = !draft.isQuick)) },
                    label = { Text("Quick reading") }
                )
            }

            form.error?.let {
                Text(errorText(it), color = MaterialTheme.colorScheme.error)
            }
        }

        // Outside the scrolling column, so it stays on screen above the keyboard.
        HorizontalDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val ready = form.loaded && draft.title.isNotBlank()
            Button(
                onClick = { viewModel.save(startDay0 = false) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                enabled = ready
            ) { Text("Save to Master list") }
            if (form.canRead) {
                OutlinedButton(
                    onClick = { viewModel.save(startDay0 = false, startReading = true) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    enabled = ready
                ) { Text("Save & start reading", color = RecallColors.Pass) }
            }
            if (form.canStart) {
                OutlinedButton(
                    onClick = { viewModel.save(startDay0 = true) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    enabled = ready
                ) { Text("Save & Start Day 0") }
            }
        }
    }
}

@Composable
private fun SystemPicker(
    selected: String?,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("System: ${selected ?: LibraryIndex.UNTAGGED}")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

private fun errorText(reason: InvalidReason): String = when (reason) {
    InvalidReason.BLANK_TITLE -> "Enter a title."
    InvalidReason.BLANK_NAME -> "Enter a system name."
    InvalidReason.DUPLICATE_NAME -> "A system with this name already exists."
    InvalidReason.UNKNOWN_SYSTEM -> "Choose a system again, or leave it Untagged."
    InvalidReason.BAD_PARENT -> "That parent topic is no longer available."
}
