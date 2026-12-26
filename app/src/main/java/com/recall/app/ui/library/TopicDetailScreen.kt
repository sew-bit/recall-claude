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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.Labels
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.components.MiniButton
import com.recall.app.ui.components.RatingButtons
import com.recall.app.ui.components.RungPill
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.components.shortDate
import com.recall.app.ui.components.undoLabel
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder
import java.time.Instant
import java.time.ZoneId

@Composable
fun TopicDetailScreen(
    viewModel: TopicDetailViewModel,
    onEdit: (topicId: String) -> Unit,
    onOpen: (topicId: String) -> Unit,
    onGone: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val pendingUndo by viewModel.pendingUndo.collectAsState()
    val busy by viewModel.busy.collectAsState()

    val accessibility = LocalAccessibilityManager.current
    val undoWindow = accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = 5000L,
        containsText = true,
        containsControls = true
    ) ?: 5000L
    SideEffect { viewModel.undoWindowMs = undoWindow }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDay()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state is DetailUiState.Gone) {
        if (state is DetailUiState.Gone) onGone()
    }

    // As on Today, the snackbar sits below the content so it never covers it.
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val current = state
            if (current is DetailUiState.Content) {
                DetailContent(
                    current, busy, viewModel, onEdit, onOpen,
                    showLastUndo = pendingUndo == null // the snackbar offers it meanwhile
                )
            }
        }
        UndoSnackbar(
            token = pendingUndo?.token,
            title = pendingUndo?.title,
            onUndo = viewModel::undo,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DetailContent(
    content: DetailUiState.Content,
    busy: Boolean,
    viewModel: TopicDetailViewModel,
    onEdit: (String) -> Unit,
    onOpen: (String) -> Unit,
    showLastUndo: Boolean
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var newSubtopic by rememberSaveable { mutableStateOf("") }
    val container = content.subtopics.isNotEmpty()

    if (confirmDelete) {
        DeleteConfirmDialog(
            name = content.title,
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
            consequence = content.subtopics.size.takeIf { it > 0 }?.let {
                "Its $it subtopic(s) will be kept as separate topics."
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = content.title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall
                )
                OverflowMenu(
                    content = content,
                    busy = busy,
                    viewModel = viewModel,
                    onEdit = { onEdit(content.id) },
                    onDelete = { confirmDelete = true }
                )
            }
        }

        item(key = "facts") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content.parentId?.let { parentId ->
                    TextButton(onClick = { onOpen(parentId) }) {
                        Text("Subtopic of ${content.parentTitle}")
                    }
                }
                Text(
                    text = content.systemName ?: LibraryIndex.UNTAGGED,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (content.quick) Text("${Labels.QUICK} reading")
                if (container) {
                    Text("${Labels.subtopics(content.subtopics.size)} · reviewed through its parts")
                } else if (content.startedOn != null) {
                    Text(
                        "${Labels.STARTED} ${shortDate(content.startedOn)} · not finished",
                        color = RecallColors.Pass
                    )
                } else if (content.draft) {
                    Text("${Labels.NOT_STARTED} · in the Master list")
                } else {
                    Text("R${content.rung} · Lapses ${content.lapses}")
                    content.nextDue?.let { due ->
                        Text("Next due ${shortDate(due)}")
                    }
                    if (!content.archived && content.daysOverdue > 0) {
                        Text("Overdue ${content.daysOverdue}d", color = RecallColors.Overdue)
                    } else if (!content.archived && content.daysOverdue == 0L) {
                        Text("Due today")
                    }
                }
                if (content.archived) Text("Archived")
            }
        }

        content.lastReading?.takeIf { showLastUndo }?.let { last ->
            item(key = "undo-last") {
                TextButton(onClick = viewModel::undoLastReading, enabled = !busy) {
                    Text(
                        "Undo ${undoLabel(last.action)} · " + shortDate(
                            Scheduler.localDate(
                                Instant.ofEpochMilli(last.actedAt), ZoneId.systemDefault()
                            )
                        )
                    )
                }
            }
        }

        if (content.archived) {
            item(key = "unarchive") {
                OutlinedButton(onClick = viewModel::unarchive) { Text("Unarchive") }
            }
        } else if (content.draft && !container) {
            item(key = "start") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (content.startedOn == null) {
                        Button(
                            onClick = viewModel::startReading,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("Start reading") }
                    }
                    OutlinedButton(
                        onClick = viewModel::startDay0,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Finished reading · Start Day 0", color = RecallColors.Pass) }
                    if (content.startedOn != null) {
                        TextButton(onClick = viewModel::stopReading) {
                            Text("Return to Master list")
                        }
                    }
                }
            }
        } else if (content.canReview) {
            item(key = "review") {
                RatingButtons(
                    rung = content.rung,
                    busy = busy,
                    onLapse = { viewModel.lapse(content.title) },
                    onHold = { viewModel.hold(content.title) },
                    onPass = { viewModel.pass(content.title) }
                )
            }
        }

        // One level only: a subtopic has no subtopics of its own, and a Quick reading has none.
        if (content.parentId == null && !content.quick) {
            item(key = "subtopics-title") {
                Column {
                    HorizontalDivider()
                    Text(
                        text = "Subtopics (${content.subtopics.size})",
                        modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            items(content.subtopics, key = { it.id }) { child ->
                SubtopicLine(
                    child = child,
                    onOpen = { onOpen(child.id) },
                    onStartReading = { viewModel.startSubtopicReading(child.id) },
                    onStart = { viewModel.startSubtopic(child.id) }
                )
            }
            if (!content.archived) {
                val hint = when {
                    content.partsInherit && content.startedOn != null ->
                        "Parts added today stay started."
                    content.partsInherit ->
                        "Parts added today keep this topic's stage and date."
                    container -> "New parts wait in the Master list until started."
                    else -> null
                }
                if (hint != null) {
                    item(key = "add-hint") {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item(key = "add-subtopic") {
                    val add = {
                        viewModel.addSubtopic(newSubtopic)
                        newSubtopic = ""
                    }
                    OutlinedTextField(
                        value = newSubtopic,
                        onValueChange = { newSubtopic = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Add subtopic") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { add() })
                    )
                }
            }
        }

        // A container shows no dates. Its history is kept and returns if it stands alone again.
        if (!container) {
            item(key = "history-title") {
                Column {
                    HorizontalDivider()
                    Text(
                        text = "History (${content.history.size})",
                        modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            items(content.history) { row ->
                val action = when (row.action) {
                    ReviewAction.DONE -> "Pass"
                    ReviewAction.HOLD -> "Hold"
                    ReviewAction.RESET -> "Lapse"
                }
                Text(
                    listOfNotNull(shortDate(row.date), row.rung?.let { "R$it" }, action)
                        .joinToString(" · ")
                )
            }
        }
    }
}

@Composable
private fun SubtopicLine(
    child: SubtopicRow,
    onOpen: () -> Unit,
    onStartReading: () -> Unit,
    onStart: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = child.title,
            modifier = Modifier
                .weight(1f)
                .clickable(onClickLabel = "Open subtopic", onClick = onOpen)
                .padding(vertical = 12.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = if (child.started) RecallColors.Pass else MaterialTheme.colorScheme.onSurface
        )
        when {
            child.archived -> Text("Archived", color = MaterialTheme.colorScheme.onSurfaceVariant)
            child.started -> MiniButton("Day 0", "Start Day 0 for ${child.title}", onStart)
            child.draft -> MiniButton(
                "Start", "Start reading ${child.title}", onStartReading, color = RecallColors.Pass
            )
            else -> RungPill("R${child.rung}")
        }
    }
}

@Composable
private fun OverflowMenu(
    content: DetailUiState.Content,
    busy: Boolean,
    viewModel: TopicDetailViewModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var open by remember { mutableStateOf(false) }

    val entries = buildList<Triple<String, Boolean, () -> Unit>> {
        add(Triple("Edit", true, onEdit))
        if (!content.draft && !content.archived && content.subtopics.isEmpty()) {
            val due = content.canReview && !busy
            add(Triple("Snooze 1d", due) { viewModel.snooze(content.title, Snooze.ONE_DAY) })
            add(Triple("Snooze 3d", due) { viewModel.snooze(content.title, Snooze.THREE_DAYS) })
        }
        if (content.archived) {
            add(Triple("Unarchive", true) { viewModel.unarchive() })
        } else {
            add(Triple("Archive", !busy) { viewModel.archive(content.title) })
        }
        add(Triple("Delete", true, onDelete))
    }

    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
        ) {
            entries.forEach { (label, enabled, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        action()
                    }
                )
            }
        }
    }
}
