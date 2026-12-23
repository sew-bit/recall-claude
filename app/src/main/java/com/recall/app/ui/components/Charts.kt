package com.recall.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.recall.app.ui.theme.RecallColors

// Hand-rolled charts. Callers pass ready-made figures; nothing here computes statistics.

/** Horizontal bar filled to [fraction] of its track. */
@Composable
fun ProgressBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(color)
        )
    }
}

/** "R1  ▮▮▮▮      12": label, bar, figure. */
@Composable
fun BarRow(label: String, fraction: Float, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            modifier = Modifier.width(28.dp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ProgressBar(fraction, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        Text(
            text = value,
            modifier = Modifier.width(40.dp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace
        )
    }
}

/** Vertical bars with a label and figure under each. */
@Composable
fun ColumnChart(labels: List<String>, values: List<Int>) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        labels.zip(values).forEach { (label, value) ->
            Column(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.height(60.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp * (value.toFloat() / max))
                            .background(MaterialTheme.colorScheme.onSurface)
                    )
                }
                Text(
                    text = "$label\n$value",
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** One cell per day, oldest first, seven days to a column. */
@Composable
fun Heatmap(values: List<Int>, description: String) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        values.chunked(7).forEach { week ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                week.forEach { value ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(9.dp)
                            .background(
                                if (value == 0) empty
                                else RecallColors.Progress.copy(alpha = 0.35f + 0.65f * value / max)
                            )
                    )
                }
            }
        }
    }
}

/** Line with a dot per point, scaled from zero to the largest value. */
@Composable
fun LineChart(values: List<Int>, description: String) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .semantics { contentDescription = description }
    ) {
        val inset = 4.dp.toPx()
        val width = size.width - inset * 2
        val height = size.height - inset * 2
        val points = values.mapIndexed { index, value ->
            val x = inset + if (values.size > 1) width * index / (values.size - 1) else width / 2
            Offset(x, inset + height * (1f - value.toFloat() / max))
        }
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        points.zipWithNext { from, to ->
            drawLine(RecallColors.Progress, from, to, 2.dp.toPx())
        }
        points.forEach { drawCircle(RecallColors.Progress, 3.dp.toPx(), it) }
    }
}
