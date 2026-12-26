package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.recall.app.data.MasterList
import com.recall.app.ui.components.Chip
import com.recall.app.ui.components.MiniButton
import com.recall.app.ui.components.SearchField
import com.recall.app.ui.components.SectionBand

private const val SKIPPED_SHOWN = 8

/** The general source: every topic. Choose one to start, or paste new ones, one per line. */
@Composable
fun MasterListScreen(viewModel: MasterListViewModel, onOpenDetail: (topicId: String) -> Unit) {
    val state by viewModel.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var newSystem by rememberSaveable { mutableStateOf<String?>(null) }

    val text = viewModel.text
    val plan = remember(text, state.targetTitles) { MasterList.plan(text, state.targetTitles) }
    val targetName = state.systems.firstOrNull { it.id == state.targetSystemId }?.name
        ?: LibraryIndex.UNTAGGED

    Column(Modifier.fillMaxSize().imePadding()) {
        SearchField(
            query = query,
            onQueryChange = {
                query = it
                viewModel.setQuery(it)
            },
            placeholder = "Search the master list...",
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "all") { Chip("All", state.chip == null, { viewModel.select(null) }) }
            val chips = state.systems.map { it.id to it.name } +
                (MasterListViewModel.UNTAGGED to LibraryIndex.UNTAGGED)
            items(chips, key = { it.first }) { (id, name) ->
                Chip(name, state.chip == id, { viewModel.select(id) })
            }
        }
        HorizontalDivider()

        LazyColumn(Modifier.fillMaxSize()) {
            if (state.loading) return@LazyColumn

            item(key = "tools") {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniButton(
                        if (adding) "Close" else "+ Add topics", "Add topics",
                        onClick = { adding = !adding }
                    )
                    MiniButton("+ System", "New system", onClick = { newSystem = "" })
                }
            }

            newSystem?.let { name ->
                item(key = "new-system") {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { newSystem = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("System name") },
                            singleLine = true
                        )
                        TextButton(
                            onClick = {
                                if (name.isNotBlank()) viewModel.createSystem(name)
                                newSystem = null
                            }
                        ) { Text(if (name.isBlank()) "Cancel" else "Add") }
                    }
                }
            }

            if (adding) {
                item(key = "input") {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { viewModel.text = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Paste topics, one per line") },
                            minLines = 4,
                            maxLines = 10,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            )
                        )
                        Text(
                            "Into $targetName · New ${plan.added.size} · " +
                                "Skipped ${plan.skipped.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (plan.skipped.isNotEmpty()) {
                            val more = plan.skipped.size - SKIPPED_SHOWN
                            Text(
                                text = "Already listed or repeated: " +
                                    plan.skipped.take(SKIPPED_SHOWN).joinToString(", ") +
                                    if (more > 0) " and $more more" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = viewModel::import,
                            enabled = plan.added.isNotEmpty(),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Add ${plan.added.size} to the list") }
                    }
                }
            }
            viewModel.message?.let { message ->
                item(key = "message") {
                    Text(message, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                }
            }

            if (state.groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = if (state.total == 0) "No topics yet" else "No topics here",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            state.groups.forEach { group ->
                item(key = "system-${group.systemId}") {
                    SectionBand(group.name, group.rows.size)
                }
                items(group.rows, key = { it.id }) { row ->
                    TopicRow(
                        topic = row,
                        showSystem = false,
                        onClick = { onOpenDetail(row.id) },
                        onStartReading = { viewModel.startReading(row.id) },
                        onStartDay0 = { viewModel.startDay0(row.id) }
                    )
                }
            }
        }
    }
}
