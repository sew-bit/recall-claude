package com.recall.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.components.DeleteConfirmDialog
import com.recall.app.ui.components.LedgerCard
import com.recall.app.ui.components.SectionLabel
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.components.rungWithInterval
import com.recall.app.ui.components.shortDate
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder

@Composable
fun TopicDetailScreen(
    viewModel: TopicDetailViewModel,
    onEdit: (topicId: String) -> Unit,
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
                DetailContent(current, busy, viewModel, onEdit)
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
    onEdit: (String) -> Unit
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    if (confirmDelete) {
        DeleteConfirmDialog(
            name = content.title,
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = content.title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                    Text(
                        text = content.systemName ?: LibraryIndex.UNTAGGED,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OverflowMenu(
                    content = content,
                    busy = busy,
                    viewModel = viewModel,
                    onEdit = { onEdit(content.id) },
                    onDelete = { confirmDelete = true }
                )
            }
        }

        item(key = "facts") { Facts(content) }

        if (content.archived) {
            item(key = "unarchive") {
                OutlinedButton(
                    onClick = viewModel::unarchive,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Unarchive") }
            }
        } else if (content.draft) {
            item(key = "start") {
                Button(
                    onClick = viewModel::startDay0,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Start Day 0") }
            }
        } else if (content.canReview) {
            item(key = "review") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.lapse(content.title) },
                        enabled = !busy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Lapse") }
                    OutlinedButton(
                        onClick = { viewModel.pass(content.title) },
                        enabled = !busy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Pass") }
                }
            }
        }

        item(key = "history") { History(content.history) }
    }
}

/** Rung · Next due · Lapses in one hairline box. A Draft has neither rung nor date. */
@Composable
private fun Facts(content: DetailUiState.Content) {
    val overdue = !content.archived && !content.draft && content.daysOverdue > 0
    val due = when {
        content.archived -> "Archived"
        content.draft -> "Draft"
        overdue -> "Overdue ${content.daysOverdue}d"
        content.canReview -> "Due today"
        else -> content.nextDue?.let(::shortDate) ?: "—"
    }
    LedgerCard(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Fact("Rung", if (content.draft) "—" else rungWithInterval(content.rung))
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Fact(
                "Next due",
                due,
                if (overdue) RecallColors.Overdue else MaterialTheme.colorScheme.onSurface
            )
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Fact("Lapses", "${content.lapses}")
        }
    }
}

@Composable
private fun RowScope.Fact(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(
        Modifier
            .weight(1f)
            .padding(10.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        SectionLabel(label)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            fontFamily = FontFamily.Monospace,
            color = color
        )
    }
}

@Composable
private fun History(history: List<HistoryRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("History (${history.size})")
        if (history.isEmpty()) {
            Text(
                text = "No reviews yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LedgerCard(color = MaterialTheme.colorScheme.background) {
                history.forEachIndexed { index, row ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    HistoryLine(row)
                }
            }
        }
    }
}

@Composable
private fun HistoryLine(row: HistoryRow) {
    val action = when (row.action) {
        ReviewAction.DONE -> "Pass"
        ReviewAction.RESET -> "Lapse"
    }
    val change = row.rung?.let { from ->
        val to = when (row.action) {
            ReviewAction.DONE -> Ladder.advance(from)
            ReviewAction.RESET -> Ladder.MIN_RUNG
        }
        "R$from → R$to"
    } ?: ""
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = shortDate(row.date),
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = action, style = MaterialTheme.typography.labelMedium)
        Text(
            text = change,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
        if (!content.draft && !content.archived) {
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
            Icon(Icons.Outlined.MoreVert, contentDescription = "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
