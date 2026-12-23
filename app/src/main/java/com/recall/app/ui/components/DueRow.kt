package com.recall.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.scheduler.Ladder
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

fun shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMM yyyy"))

/** "R2 · 4d": the rung and the interval that rung stands for. */
fun rungWithInterval(rung: Int): String = "R$rung · ${Ladder.intervalFor(rung)}d"

/** Tap opens the triage drawer. The Pass button, right-swipe and TalkBack action pass. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueRow(
    title: String,
    systemName: String?,
    rung: Int,
    daysOverdue: Long,
    isOpen: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onPass: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnPass by rememberUpdatedState(onPass)
    val swipeState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd) currentOnPass()
            false // the row snaps back; it leaves only when the database changes
        },
        positionalThreshold = { distance -> distance * 0.4f }
    )
    val container: Color =
        if (isOpen) MaterialTheme.colorScheme.surfaceContainer
        else MaterialTheme.colorScheme.background

    SwipeToDismissBox(
        state = swipeState,
        modifier = modifier,
        enableDismissFromStartToEnd = !busy,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            if (swipeState.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                Box(Modifier.align(Alignment.CenterVertically).padding(start = 16.dp)) {
                    Text("Pass", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(container)
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = if (isOpen) "Close triage" else "Open triage",
                        onClick = onToggle
                    )
                    .semantics(mergeDescendants = true) {
                        stateDescription = if (isOpen) "Expanded" else "Collapsed"
                        if (!busy) {
                            customActions = listOf(
                                CustomAccessibilityAction("Pass") {
                                    currentOnPass()
                                    true
                                }
                            )
                        }
                    }
                    .padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = systemName ?: "Untagged",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    RungPill(rungWithInterval(rung))
                    Text(
                        text = if (daysOverdue > 0) "Overdue ${daysOverdue}d" else "Due today",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (daysOverdue > 0) RecallColors.Overdue
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = onPass,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier
                    .widthIn(min = 56.dp)
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Pass $title" }
            ) { Text("Pass") }
        }
    }
}

@Composable
fun TriageDrawer(
    rung: Int,
    dueDate: LocalDate,
    lastReviewed: LocalDate?,
    lapses: Int,
    busy: Boolean,
    onLapse: () -> Unit,
    onSnooze: () -> Unit,
    onPass: () -> Unit,
    onSnoozeThreeDays: () -> Unit,
    onArchive: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 14.dp, end = 4.dp, bottom = 10.dp)
    ) {
        Text(
            text = "Due ${shortDate(dueDate)} · Last reviewed " +
                "${lastReviewed?.let(::shortDate) ?: "never"} · Lapses $lapses",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple("Lapse", "→ R${Ladder.MIN_RUNG}", onLapse),
                Triple("Snooze", "+1d", onSnooze),
                Triple("Pass", "→ R${Ladder.advance(rung)}", onPass)
            ).forEach { (label, effect, action) ->
                OutlinedButton(
                    onClick = action,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = effect,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, enabled = !busy) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More actions")
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.sheetBorder(MaterialTheme.shapes.extraSmall)
                ) {
                    listOf(
                        "Snooze 3d" to onSnoozeThreeDays,
                        "Archive" to onArchive
                    ).forEach { (label, action) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            enabled = !busy,
                            onClick = {
                                menuOpen = false
                                action()
                            }
                        )
                    }
                }
            }
        }
    }
}
