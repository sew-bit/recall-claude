package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.unit.dp
import com.recall.app.data.InvalidReason
import com.recall.app.data.SystemEntity
import com.recall.app.ui.components.SectionLabel
import com.recall.app.ui.theme.sheetBorder
import kotlinx.coroutines.Dispatchers

/** Title and optional system. Adding saves a Draft unless Day 0 is started with it. */
@Composable
fun AddEditScreen(viewModel: LibraryViewModel, onFinished: () -> Unit) {
    // Immediate dispatch keeps the text cursor stable while typing.
    val form by viewModel.form.collectAsState(Dispatchers.Main.immediate)
    val draft = form.draft
    var newSystemName by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(form.finished) {
        if (form.finished) onFinished()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionLabel("Topic title")
            OutlinedTextField(
                value = draft.title,
                onValueChange = { viewModel.updateDraft(draft.copy(title = it)) },
                modifier = Modifier.fillMaxWidth(),
                enabled = form.loaded,
                placeholder = { Text("e.g. Hepatorenal syndrome criteria") },
                singleLine = true,
                shape = MaterialTheme.shapes.small
            )

            SectionLabel("System (optional)")
            SystemPicker(
                systems = form.systems,
                selectedId = draft.systemId,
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
                    singleLine = true,
                    shape = MaterialTheme.shapes.small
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

            form.error?.let {
                Text(errorText(it), color = MaterialTheme.colorScheme.error)
            }
        }

        // Sticky save bar.
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Button(
                onClick = { viewModel.save(startDay0 = false) },
                enabled = form.loaded,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Save") }
            if (form.canStart) {
                OutlinedButton(
                    onClick = { viewModel.save(startDay0 = true) },
                    enabled = form.loaded,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Save & Start Day 0") }
            }
        }
    }
}

@Composable
private fun SystemPicker(
    systems: List<SystemEntity>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val selected = systems.firstOrNull { it.id == selectedId }?.name ?: LibraryIndex.UNTAGGED

    Box {
        OutlinedButton(
            onClick = { open = true },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(selected) }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            val options: List<Pair<String?, String>> =
                listOf<Pair<String?, String>>(null to LibraryIndex.UNTAGGED) +
                    systems.map { it.id to it.name }
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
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
    InvalidReason.UNKNOWN_SYSTEM -> "That system no longer exists. Choose another."
}
