package com.recall.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.ui.Labels
import com.recall.app.ui.components.MiniButton
import com.recall.app.ui.components.RungPill
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle
import java.time.LocalDate

/** One topic in the Library or the Master list, with the next step for its state. */
@Composable
fun TopicRow(
    topic: LibraryRow,
    showSystem: Boolean,
    onClick: () -> Unit,
    onStartReading: () -> Unit,
    onStartDay0: () -> Unit
) {
    val split = topic.subtopicCount > 0
    // Search and Archived are not grouped, so the system is named on the row instead.
    val detail = listOfNotNull(
        if (showSystem) topic.systemName ?: LibraryIndex.UNTAGGED else null,
        topic.parentTitle?.let { "in $it" },
        if (topic.quick) Labels.QUICK else null,
        if (split) Labels.subtopics(topic.subtopicCount) else null
    ).joinToString(" · ")

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = if (topic.nested) "Open subtopic" else "Open topic",
                    onClick = onClick
                )
                .heightIn(min = 52.dp)
                .padding(
                    start = if (topic.nested) 34.dp else 14.dp,
                    end = 14.dp, top = 6.dp, bottom = 6.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = topic.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        topic.archived -> MaterialTheme.colorScheme.onSurfaceVariant
                        topic.started -> RecallColors.Pass
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = monoStyle(10f),
                        color = RecallColors.Faint
                    )
                }
            }
            val due = LibraryIndex.dueText(topic, LocalDate.now())
            when {
                topic.archived -> Status("Archived")
                split -> Unit // its parts carry the stages and dates
                due != null -> {
                    RungPill("R${topic.rung}")
                    Text(
                        text = due,
                        style = monoStyle(10f),
                        color = if (due.startsWith("Overdue")) RecallColors.Overdue
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                topic.started -> {
                    Status(Labels.STARTED, RecallColors.Pass)
                    MiniButton("Day 0", "Start Day 0 for ${topic.title}", onStartDay0)
                }
                else -> {
                    Status(Labels.NOT_STARTED)
                    MiniButton(
                        "Start", "Start reading ${topic.title}", onStartReading,
                        color = RecallColors.Pass
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun Status(
    text: String,
    color: androidx.compose.ui.graphics.Color = RecallColors.Faint
) {
    Text(text = text, style = monoStyle(10f), color = color, maxLines = 1)
}
