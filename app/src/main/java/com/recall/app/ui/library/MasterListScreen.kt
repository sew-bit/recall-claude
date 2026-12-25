package com.recall.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.foundation.text.KeyboardOptions
import com.recall.app.data.MasterList
import com.recall.app.ui.Labels
import com.recall.app.ui.theme.RecallColors

private const val SKIPPED_SHOWN = 8

/** Per system: paste one topic per line, check the counts, add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MasterListScreen(viewModel: MasterListViewModel, onOpenDetail: (topicId: String) -> Unit) {
    val state by viewModel.state.collectAsState()
    var newSystem by rememberSaveable { mutableStateOf<String?>(null) }

    val text = viewModel.text
    val plan = remember(text, state.topics) {
        MasterList.plan(text, state.topics.map { it.title })
    }
    val containers = remember(state.topics) { state.topics.mapNotNull { it.parentId }.toSet() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.loading) return@LazyColumn

        item(key = "systems") {
            val chips: List<Pair<String?, String>> =
                state.systems.map { it.id to it.name } + (null to LibraryIndex.UNTAGGED)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chips, key = { it.first ?: "" }) { (id, name) ->
                    FilterChip(
                        selected = state.systemId == id,
                        onClick = { viewModel.select(id) },
                        label = { Text(name) }
                    )
                }
            }
        }

        item(key = "new-system") {
            val name = newSystem
            if (name == null) {
                TextButton(onClick = { newSystem = "" }) { Text("New system") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        item(key = "input") {
            OutlinedTextField(
                value = text,
                onValueChange = { viewModel.text = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Paste topics, one per line") },
                minLines = 5,
                maxLines = 10,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )
        }

        item(key = "preview") {
            Text("New ${plan.added.size} · Skipped ${plan.skipped.size}")
        }
        if (plan.skipped.isNotEmpty()) {
            item(key = "skipped") {
                val more = plan.skipped.size - SKIPPED_SHOWN
                Text(
                    text = "Already listed or repeated: " +
                        plan.skipped.take(SKIPPED_SHOWN).joinToString(", ") +
                        if (more > 0) " and $more more" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "import") {
            Button(
                onClick = viewModel::import,
                enabled = plan.added.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Add ${plan.added.size} as ${Labels.UNSCHEDULED}") }
        }
        viewModel.message?.let { message ->
            item(key = "message") { Text(message) }
        }

        item(key = "list-title") {
            HorizontalDivider()
            Text(
                text = "In this system (${state.topics.size})",
                modifier = Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.titleMedium
            )
        }
        items(state.topics, key = { it.id }) { topic ->
            val status = listOfNotNull(
                if (topic.isQuick) Labels.QUICK else null,
                when {
                    topic.archivedAt != null -> "Archived"
                    topic.id in containers -> "Has subtopics"
                    topic.isDraft -> Labels.UNSCHEDULED
                    else -> "R${topic.rung}"
                }
            ).joinToString(" · ")
            Text(
                text = "${topic.title}  ·  $status",
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDetail(topic.id) }
                    .padding(vertical = 12.dp),
                maxLines = 2,
                color = if (topic.isDraft) MaterialTheme.colorScheme.onSurface else RecallColors.Progress
            )
        }
    }
}
