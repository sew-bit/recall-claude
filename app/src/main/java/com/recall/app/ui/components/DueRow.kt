package com.recall.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.scheduler.Ladder
import com.recall.app.ui.Labels
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

fun shortDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))

/** Tap opens the drawer. Right-swipe and the TalkBack action pass. */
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
    modifier: Modifier = Modifier,
    parentTitle: String? = null,
    quick: Boolean = false
) {
    val currentOnPass by rememberUpdatedState(onPass)
    val swipeState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd) currentOnPass()
            false // the row snaps back; it leaves only when the database changes
        },
        positionalThreshold = { distance -> distance * 0.4f }
    )
    val state = if (daysOverdue > 0) RecallColors.Overdue else RecallColors.Due

    SwipeToDismissBox(
        state = swipeState,
        modifier = modifier,
        enableDismissFromStartToEnd = !busy,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            if (swipeState.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                Box(Modifier.align(Alignment.CenterVertically).padding(start = 16.dp)) {
                    Text(
                        "Pass",
                        style = MaterialTheme.typography.labelLarge,
                        color = RecallColors.Pass
                    )
                }
            }
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isOpen) MaterialTheme.colorScheme.surfaceContainer
                    else MaterialTheme.colorScheme.surface
                )
                .clickable(
                    onClickLabel = if (isOpen) "Close actions" else "Open actions",
                    onClick = onToggle
                )
                .semantics {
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
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusDot(state)
                    Text(
                        text = title,
                        maxLines = if (isOpen) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                Text(
                    text = listOfNotNull(
                        systemName ?: "Untagged",
                        parentTitle?.let { "in $it" },
                        if (quick) Labels.QUICK else null
                    ).joinToString(" · "),
                    modifier = Modifier.padding(start = 14.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = monoStyle(10f),
                    color = RecallColors.Faint
                )
            }
            RungPill("R$rung · ${Ladder.intervalFor(rung)}d")
            Text(
                text = if (daysOverdue > 0) "-${daysOverdue}d" else "DUE",
                modifier = Modifier.width(38.dp),
                textAlign = TextAlign.End,
                style = monoStyle(10f),
                color = state
            )
        }
    }
}

/** Lapse, Hold and Pass, each showing the stage it leads to. */
@Composable
fun RatingButtons(rung: Int, busy: Boolean, onLapse: () -> Unit, onHold: () -> Unit, onPass: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ActionTile(
            "Lapse", "→ R${Ladder.lapse(rung)}", RecallColors.Overdue, !busy, onLapse,
            Modifier.weight(1f)
        )
        ActionTile(
            "Hold", "→ R$rung", RecallColors.Due, !busy, onHold,
            Modifier.weight(1f), tinted = false
        )
        ActionTile(
            "Pass", "→ R${Ladder.advance(rung)}", RecallColors.Pass, !busy, onPass,
            Modifier.weight(1f)
        )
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
    onHold: () -> Unit,
    onPass: () -> Unit,
    onSnooze: () -> Unit,
    onSnoozeThreeDays: () -> Unit,
    onArchive: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Last: ${lastReviewed?.let(::shortDate) ?: "never"} · Due ${shortDate(dueDate)}",
                style = monoStyle(10.5f),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Lapses: $lapses",
                style = monoStyle(10.5f),
                color = if (lapses > 0) RecallColors.Overdue else RecallColors.Due
            )
        }
        RatingButtons(rung, busy, onLapse, onHold, onPass)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            MiniButton("Snooze 1d", "Snooze 1 day", onSnooze, color = muted, enabled = !busy)
            MiniButton("Snooze 3d", "Snooze 3 days", onSnoozeThreeDays, color = muted, enabled = !busy)
            MiniButton("Archive", "Archive", onArchive, color = muted, enabled = !busy)
        }
    }
}
