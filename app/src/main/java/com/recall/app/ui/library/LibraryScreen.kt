package com.recall.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.data.SystemEntity
import com.recall.app.ui.Labels
import com.recall.app.ui.components.DeleteBlockedDialog
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.theme.RecallColors

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenArchived: () -> Unit,
    onOpenDetail: (topicId: String) -> Unit,
    onAdd: (systemId: String?) -> Unit,
    /** Reports the selected system chip, so Quick add files into it. */
    onSystemFilter: (systemId: String?) -> Unit = {},
    onMasterList: (systemId: String?) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(state.loading, state.filter) {
        if (!state.loading) onSystemFilter((state.filter as? LibraryFilter.BySystem)?.systemId)
    }
    // Held locally so typing never waits on the database flow.
    var query by rememberSaveable { mutableStateOf("") }
    val form by viewModel.form.collectAsState()
    var systemToDelete by remember { mutableStateOf<SystemEntity?>(null) }

    systemToDelete?.let { system ->
        DeleteConfirmDialog(
            name = system.name,
            onConfirm = {
                viewModel.deleteSystem(system.id)
                systemToDelete = null
            },
            onDismiss = { systemToDelete = null }
        )
    }
    form.deleteBlocked?.let { blocked ->
        DeleteBlockedDialog(blocked, onDismiss = viewModel::clearDeleteBlocked)
    }

    @Composable
    fun Entry(topic: LibraryRow, showSystem: Boolean) {
        TopicRow(
            topic = topic,
            showSystem = showSystem,
            onClick = { onOpenDetail(topic.id) },
            onStart = { viewModel.startDay0(topic.id) }
        )
    }

    if (state.view == LibraryView.ARCHIVED) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (!state.loading && state.archived.isEmpty()) {
                item(key = "empty") { Note("Nothing archived") }
            }
            items(state.archived, key = { it.id }) { Entry(it, showSystem = true) }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            SearchBar(
                query = query,
                onQueryChange = {
                    query = it
                    viewModel.setQuery(it)
                }
            )
            val searching = query.isNotBlank()
            // Search covers everything, so the chips are hidden rather than seeming to apply.
            if (!searching) FilterChips(state, viewModel::setFilter)

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 88.dp) // keeps rows clear of the add button
            ) {
                if (state.loading) return@LazyColumn
                if (searching) {
                    if (state.results.isEmpty() && state.query == query) {
                        item(key = "empty") { Note("No matches") }
                    }
                    items(state.results, key = { it.id }) { Entry(it, showSystem = true) }
                    return@LazyColumn
                }

                val filter = state.filter
                item(key = "entry-master") {
                    TextButton(
                        onClick = { onMasterList((filter as? LibraryFilter.BySystem)?.systemId) },
                        modifier = Modifier.padding(start = 4.dp)
                    ) { Text("Master list") }
                }
                if (state.groups.isEmpty()) {
                    item(key = "empty") {
                        Note(
                            when (filter) {
                                LibraryFilter.Drafts -> "Nothing under ${Labels.UNSCHEDULED}"
                                LibraryFilter.Quick -> "No quick readings"
                                else -> "No topics here"
                            }
                        )
                    }
                    // Only an empty system can be deleted, so this is where the action lives.
                    if (filter is LibraryFilter.BySystem) {
                        item(key = "delete-system") {
                            TextButton(
                                onClick = {
                                    systemToDelete =
                                        state.systems.firstOrNull { it.id == filter.systemId }
                                },
                                modifier = Modifier.padding(start = 4.dp)
                            ) { Text("Delete system") }
                        }
                    }
                }
                state.groups.forEach { group ->
                    if (filter !is LibraryFilter.BySystem) {
                        item(key = "system-${group.systemId}") { GroupHeader(group.name) }
                    }
                    items(group.rows, key = { it.id }) { Entry(it, showSystem = false) }
                }
                item(key = "entry-archived") {
                    Text(
                        text = "Archived (${state.archived.size})",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenArchived)
                            .padding(16.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { onAdd((state.filter as? LibraryFilter.BySystem)?.systemId) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "Add topic")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterChips(state: LibraryUiState, onSelect: (LibraryFilter) -> Unit) {
    val chips = buildList<Pair<LibraryFilter, String>> {
        add(LibraryFilter.All to "All")
        state.systems.forEach { add(LibraryFilter.BySystem(it.id) to it.name) }
        add(LibraryFilter.Quick to Labels.QUICK)
        add(LibraryFilter.Drafts to Labels.UNSCHEDULED)
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.first.key }) { (filter, label) ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { onSelect(filter) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        singleLine = true,
        placeholder = { Text("Search") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                }
            }
        }
    )
}

@Composable
private fun GroupHeader(name: String) {
    Text(
        text = name,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun TopicRow(
    topic: LibraryRow,
    showSystem: Boolean,
    onClick: () -> Unit,
    onStart: () -> Unit
) {
    // Search and Archived are not grouped, so the system is named on the row instead.
    val detail = listOfNotNull(
        if (showSystem) topic.systemName ?: LibraryIndex.UNTAGGED else null,
        topic.parentTitle?.let { "in $it" },
        if (topic.quick) Labels.QUICK else null,
        if (topic.subtopicCount > 0) Labels.subtopics(topic.subtopicCount) else null,
        if (topic.draft && topic.subtopicCount == 0) Labels.UNSCHEDULED else null,
        if (topic.archived) "Archived" else null
    ).joinToString(" · ")

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = if (topic.nested) "Open subtopic" else null,
                        onClick = onClick
                    )
                    .heightIn(min = 56.dp)
                    .padding(
                        start = if (topic.nested) 40.dp else 16.dp,
                        end = 16.dp, top = 8.dp, bottom = 8.dp
                    ),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = topic.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (topic.draft) MaterialTheme.colorScheme.onSurface else RecallColors.Progress
                )
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            when {
                topic.subtopicCount > 0 -> Unit // no date, stage or Day 0 of its own
                !topic.draft -> Text(
                    text = "R${topic.rung}",
                    modifier = Modifier.padding(end = 16.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                !topic.archived -> TextButton(
                    onClick = onStart,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "Start Day 0 for ${topic.title}" }
                ) { Text("Start Day 0") }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(16.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
