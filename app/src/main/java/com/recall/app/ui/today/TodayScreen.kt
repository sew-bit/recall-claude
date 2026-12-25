package com.recall.app.ui.today

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.Labels
import com.recall.app.ui.components.DueRow
import com.recall.app.ui.components.TriageDrawer
import com.recall.app.ui.components.UndoSnackbar
import com.recall.app.ui.components.shortDate
import com.recall.app.ui.components.undoLabel
import com.recall.app.ui.theme.RecallColors

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onAddTopic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val pending by viewModel.pendingUndo.collectAsState()
    val busy by viewModel.busy.collectAsState()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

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

    val listState = rememberLazyListState()
    val viewportHeight by remember { derivedStateOf { listState.layoutInfo.viewportSize.height } }

    // The snackbar sits below the list, not over it, so it can never cover the drawer.
    Column(modifier.fillMaxSize()) {
        if (!state.loading) Header(state)
        // Stays after the snackbar has gone, and after a restart.
        state.lastReading?.takeIf { pending == null }?.let { last ->
            TextButton(
                onClick = viewModel::undoLastReading,
                enabled = !busy,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Text(
                    text = "Undo ${undoLabel(last.action)}: ${last.title}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> Unit
                !state.hasTopics -> EmptyState(
                    if (state.hasDrafts) "Nothing scheduled yet" else "No topics yet"
                ) {
                    if (state.hasDrafts) {
                        Text(
                            text = "Start Day 0 from Library → ${Labels.UNSCHEDULED}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = onAddTopic) { Text("Add a topic") }
                }
                state.remaining == 0 -> EmptyState("Queue clear") {
                    Text(
                        text = state.nextDue?.let { "Next due ${shortDate(it)}" }
                            ?: "Nothing scheduled",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(state.rows, key = { it.id }) { row ->
                        val open = openId == row.id
                        val requester = remember { BringIntoViewRequester() }
                        LaunchedEffect(open, viewportHeight) {
                            if (open) {
                                withFrameNanos { }
                                requester.bringIntoView()
                            }
                        }
                        fun act(action: () -> Unit): () -> Unit = {
                            openId = null
                            action()
                        }
                        Column(Modifier.bringIntoViewRequester(requester)) {
                            DueRow(
                                title = row.title,
                                systemName = row.systemName,
                                parentTitle = row.parentTitle,
                                quick = row.quick,
                                rung = row.rung,
                                daysOverdue = row.daysOverdue,
                                isOpen = open,
                                busy = busy,
                                onToggle = { openId = if (open) null else row.id },
                                onPass = { viewModel.pass(row) }
                            )
                            if (open) {
                                TriageDrawer(
                                    dueDate = row.dueDate,
                                    lastReviewed = row.lastReviewed,
                                    lapses = row.lapses,
                                    busy = busy,
                                    onLapse = act { viewModel.lapse(row) },
                                    onSnooze = act { viewModel.snooze(row, Snooze.ONE_DAY) },
                                    onPass = act { viewModel.pass(row) },
                                    onSnoozeThreeDays = act {
                                        viewModel.snooze(row, Snooze.THREE_DAYS)
                                    },
                                    onArchive = act { viewModel.archive(row) }
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                    if (state.remaining > Scheduler.DAILY_CAP) {
                        item(key = "expander") {
                            TextButton(
                                onClick = viewModel::toggleExpanded,
                                modifier = Modifier.padding(start = 8.dp)
                            ) {
                                Text(
                                    if (state.expanded) "Show less"
                                    else "Show all (${state.remaining})"
                                )
                            }
                        }
                    }
                }
            }
        }
        UndoSnackbar(
            token = pending?.token,
            title = pending?.title,
            onUndo = viewModel::undo,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun Header(state: TodayUiState) {
    Text(
        text = buildAnnotatedString {
            if (state.overdue > 0) {
                withStyle(SpanStyle(color = RecallColors.Overdue)) {
                    append("Overdue ${state.overdue}")
                }
            } else {
                append("Overdue 0")
            }
            append(" · Due now ${state.dueNow} · Remaining ${state.remaining}")
        },
        modifier = Modifier.padding(16.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun EmptyState(message: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Text(message, style = MaterialTheme.typography.titleMedium)
        content()
    }
}
