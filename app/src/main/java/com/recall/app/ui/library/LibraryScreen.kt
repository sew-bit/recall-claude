package com.recall.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.data.SystemEntity
import com.recall.app.ui.components.DeleteBlockedDialog
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.components.RungPill
import com.recall.app.ui.components.SectionBand
import com.recall.app.ui.components.shortDate
import com.recall.app.ui.theme.RecallColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenArchived: () -> Unit,
    onOpenDetail: (topicId: String) -> Unit,
    onSystemFilter: (systemId: String?) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    // Held locally so typing never waits on the database flow.
    var query by rememberSaveable { mutableStateOf("") }
    val form by viewModel.form.collectAsState()
    var systemToDelete by remember { mutableStateOf<SystemEntity?>(null) }

    // The top bar's add button preselects the system being viewed.
    val filteredSystem = (state.filter as? LibraryFilter.BySystem)?.systemId
    LaunchedEffect(filteredSystem) { onSystemFilter(filteredSystem) }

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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(Modifier.fillMaxSize()) {
            if (state.loading) return@LazyColumn
            if (searching) {
                if (state.results.isEmpty() && state.query == query) {
                    item(key = "empty") { Note("No matches") }
                }
                items(state.results, key = { it.id }) { Entry(it, showSystem = true) }
                return@LazyColumn
            }

            val filter = state.filter
            if (state.groups.isEmpty()) {
                item(key = "empty") {
                    Note(if (filter == LibraryFilter.Drafts) "No drafts" else "No topics here")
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
                item(key = "system-${group.systemId}") {
                    SectionBand(group.name, group.rows.size)
                }
                items(group.rows, key = { it.id }) { Entry(it, showSystem = false) }
            }
            item(key = "entry-archived") {
                Text(
                    text = "Archived (${state.archived.size})",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenArchived)
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterChips(state: LibraryUiState, onSelect: (LibraryFilter) -> Unit) {
    val chips = buildList<Pair<LibraryFilter, String>> {
        add(LibraryFilter.All to "All")
        state.systems.forEach { add(LibraryFilter.BySystem(it.id) to it.name) }
        add(LibraryFilter.Drafts to "Drafts")
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.first.key }) { (filter, label) ->
            FilterChip(
                selected = state.filter == filter,
                onClick = { onSelect(filter) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
}

/** Compact search box on the elevated surface with a hairline border. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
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
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            cursorColor = MaterialTheme.colorScheme.primary
        )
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
        if (topic.draft) "Draft" else null,
        if (topic.archived) "Archived" else null
    ).joinToString(" · ")
    val due = topic.nextDue?.takeIf { !topic.archived }?.let { LocalDate.parse(it) }
    val daysOverdue = due?.let { ChronoUnit.DAYS.between(it, LocalDate.now()) } ?: 0L

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onClick)
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = topic.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                )
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            when {
                !topic.draft -> Column(horizontalAlignment = Alignment.End) {
                    RungPill("R${topic.rung}")
                    if (due != null) {
                        Text(
                            text = if (daysOverdue > 0) "Overdue ${daysOverdue}d"
                            else if (daysOverdue == 0L) "Due today"
                            else shortDate(due),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (daysOverdue > 0) RecallColors.Overdue
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                !topic.archived -> TextButton(
                    onClick = onStart,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Start Day 0 for ${topic.title}" }
                ) { Text("Start Day 0") }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
