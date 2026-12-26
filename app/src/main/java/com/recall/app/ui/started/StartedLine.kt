package com.recall.app.ui.started

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.recall.app.data.StartedTopic
import com.recall.app.ui.components.StatusDot
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle
import com.recall.app.ui.theme.sheetBorder
import kotlinx.coroutines.delay

private fun openFor(days: Long): String = when (days) {
    0L -> "today"
    1L -> "1 day"
    else -> "$days days"
}

/**
 * One green line naming a started topic; another takes its place every 3 hours. Tapping it
 * offers to read the topic or to postpone it until tomorrow.
 */
@Composable
fun StartedLine(
    viewModel: StartedViewModel,
    onRead: (topicId: String) -> Unit,
    onPick: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    // Holds the topic that was tapped, so a rotation cannot swap it under the dialog.
    var asked by remember { mutableStateOf<StartedTopic?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) delay(viewModel.tick())
        }
    }

    if (!state.loaded) return
    val current = state.current

    Column {
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(
                    onClickLabel = if (current != null) "Read or postpone" else "Open Master list"
                ) {
                    if (current != null) asked = current else onPick()
                }
                .heightIn(min = 40.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusDot(if (current != null) RecallColors.Pass else RecallColors.Faint)
            Text(
                text = when {
                    current != null -> current.title
                    state.total > 0 -> "${state.total} started · postponed until tomorrow"
                    else -> "Nothing started · pick a topic in Master"
                },
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = if (current != null) RecallColors.Pass
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (current != null) {
                Text(
                    text = "Started ${openFor(state.daysOpen)}",
                    style = monoStyle(10f),
                    color = RecallColors.Faint,
                    maxLines = 1
                )
            }
        }
    }

    asked?.let { topic ->
        AlertDialog(
            modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
            onDismissRequest = { asked = null },
            title = { Text(topic.title, style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    listOfNotNull(
                        topic.systemName ?: "Untagged",
                        topic.parentTitle?.let { "in $it" },
                        "started and not finished"
                    ).joinToString(" · ")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        asked = null
                        onRead(topic.id)
                    }
                ) { Text("Read", color = RecallColors.Pass) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        asked = null
                        viewModel.postpone(topic.id)
                    }
                ) { Text("Postpone") }
            }
        )
    }
}
