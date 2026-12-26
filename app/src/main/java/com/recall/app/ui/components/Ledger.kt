package com.recall.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle

private val ChipShape = RoundedCornerShape(6.dp)

/** Small bordered monospace tag, such as "R2 · 4d". */
@Composable
fun RungPill(text: String, modifier: Modifier = Modifier, color: Color = RecallColors.Due) {
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = monoStyle(10.5f, FontWeight.Medium),
        color = color,
        maxLines = 1
    )
}

/** Filter chip: white when selected. */
@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .heightIn(min = 40.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            modifier = Modifier
                .clip(ChipShape)
                .background(if (selected) scheme.onSurface else scheme.surfaceContainer)
                .border(
                    1.dp,
                    if (selected) scheme.onSurface else scheme.outlineVariant,
                    ChipShape
                )
                .padding(horizontal = 11.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.background else scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** A small bordered button, for the one action on a list row. */
@Composable
fun MiniButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = RecallColors.Progress,
    enabled: Boolean = true
) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            modifier = Modifier
                .clip(ChipShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ChipShape)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1
        )
    }
}

/** The 6 dp state marker in front of a title. */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(6.dp).clip(CircleShape).background(color))
}

/** Upper-case muted caption above a group. */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Text(
        text = text.uppercase(),
        modifier = modifier.semantics { heading() },
        style = monoStyle(10f),
        color = color
    )
}

/** Full-width header band for a ledger group. */
@Composable
fun SectionBand(name: String, count: Int) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionLabel(name)
            Text(text = "$count", style = monoStyle(10f), color = RecallColors.Faint)
        }
        HorizontalDivider()
    }
}

/** Hairline-bordered card, the one container style used across screens. */
@Composable
fun LedgerCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(color)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        content = content
    )
}

/** One label/value line inside a [LedgerCard]. */
@Composable
fun LedgerLine(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = value, style = monoStyle(12f, FontWeight.SemiBold), color = valueColor)
    }
}

/** One cell of the bar across the top of Today. */
data class Figure(val label: String, val value: Int, val color: Color)

@Composable
fun FigureBar(figures: List<Figure>) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            figures.forEachIndexed { index, figure ->
                if (index > 0) {
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(52.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = figure.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = RecallColors.Faint
                    )
                    Text(
                        text = "${figure.value}",
                        style = monoStyle(15f, FontWeight.SemiBold),
                        color = figure.color
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

/** Compact bordered search box. */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onSurface
        ),
        cursorBrush = SolidColor(RecallColors.Progress),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { field ->
            Row(
                Modifier.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    if (query.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = RecallColors.Faint
                        )
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    Text(
                        text = "Clear",
                        modifier = Modifier
                            .clickable { onQueryChange("") }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    )
}

/** A tinted action tile with the stage it leads to underneath. */
@Composable
fun ActionTile(
    label: String,
    note: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tinted: Boolean = true
) {
    val shape = RoundedCornerShape(8.dp)
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (tinted) color.copy(alpha = 0.10f) else scheme.surfaceVariant.copy(alpha = 0.55f))
            .border(1.dp, if (tinted) color.copy(alpha = 0.35f) else scheme.outlineVariant, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) color else RecallColors.Faint,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = note,
            style = monoStyle(9f),
            color = if (enabled) color.copy(alpha = 0.8f) else RecallColors.Faint,
            maxLines = 1
        )
    }
}
