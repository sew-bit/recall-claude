package com.recall.app.ui.stats

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.data.StatsCalculator
import com.recall.app.data.StatsData
import com.recall.app.data.StatsRange
import com.recall.app.ui.components.BarRow
import com.recall.app.ui.components.ColumnChart
import com.recall.app.ui.components.Heatmap
import com.recall.app.ui.components.LedgerCard
import com.recall.app.ui.components.LedgerLine
import com.recall.app.ui.components.LineChart
import com.recall.app.ui.components.ProgressBar
import com.recall.app.ui.components.SectionLabel
import com.recall.app.ui.theme.RecallColors
import java.time.format.DateTimeFormatter
import java.util.Locale

private val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

@Composable
fun StatsScreen(viewModel: StatsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val message by viewModel.exportMessage.collectAsState()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.exportCsv(uri, resolver) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDay()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize()) {
        RangePills(state.range, viewModel::setRange)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        state.data?.let { data ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Overview(data)
                Rungs(data)
                Systems(data)
                TextButton(onClick = viewModel::toggleDetails) {
                    Text(if (state.detailsExpanded) "▾ Hide details" else "▸ Details (5 more)")
                }
                if (state.detailsExpanded) {
                    Details(data)
                    OutlinedButton(
                        onClick = { pickFolder.launch(null) },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Export CSV") }
                    message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun RangePills(selected: StatsRange, onSelect: (StatsRange) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StatsRange.values().forEach { range ->
            val active = range == selected
            val colors = MaterialTheme.colorScheme
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(range) }),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when (range) {
                        StatsRange.TODAY -> "Today"
                        StatsRange.WEEK -> "This Week"
                        StatsRange.MONTH -> "This Month"
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) colors.primary else colors.surfaceContainer)
                        .border(
                            1.dp,
                            if (active) colors.primary else colors.outlineVariant,
                            CircleShape
                        )
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Overview(data: StatsData) {
    val percent = StatsCalculator.percent(data.done, data.planned)
    Section {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Planned ${data.planned} · Done ${data.done}",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = percentText(percent),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = RecallColors.Progress
            )
        }
        ProgressBar((percent ?: 0) / 100f, RecallColors.Progress)
    }
    LedgerCard {
        LedgerLine("On-time rate", percentText(data.onTimePercent))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LedgerLine(
            "Avg lateness",
            data.avgLatenessDays?.let { String.format(Locale.ENGLISH, "%.1fd", it) } ?: "—"
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LedgerLine(
            "Overdue now",
            "${data.overdueNow}",
            if (data.overdueNow > 0) RecallColors.Overdue else MaterialTheme.colorScheme.onSurface
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LedgerLine("New started", "${data.newStarted}")
    }
    Text(
        text = "A snoozed review passed by its new date counts as on time.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun Rungs(data: StatsData) {
    val max = (data.stageCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    Section("Rung distribution") {
        data.stageCounts.forEachIndexed { index, count ->
            BarRow("R${index + 1}", count.toFloat() / max, "$count")
        }
    }
}

@Composable
private fun Systems(data: StatsData) {
    Section("Per-system completion") {
        if (data.perSystem.isEmpty()) Muted("Nothing planned in this range")
        data.perSystem.forEach { system ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(system.systemName, style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "${system.done}/${system.planned}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ProgressBar(
                system.done.toFloat() / system.planned.coerceAtLeast(1),
                RecallColors.Progress
            )
        }
    }
}

@Composable
private fun Details(data: StatsData) {
    Section("12-week activity") {
        Heatmap(
            data.heatmap.map { it.done },
            "${data.heatmap.sumOf { it.done }} reviews passed in the last 12 weeks"
        )
    }
    Section("7-day forecast") {
        ColumnChart(data.forecast.map { it.date.format(weekday) }, data.forecast.map { it.total })
        Muted("Today includes overdue. Later reviews are not simulated.")
    }
    Section("Coverage 30d") {
        // Every active topic sits on exactly one rung, so the rung counts add up to them all.
        val active = data.stageCounts.sum()
        Text(
            text = "${percentText(data.coverage30dPercent)} of $active active",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace
        )
    }
    Section("8-week completion trend") {
        LineChart(
            data.trend.map { it.done },
            "Reviews passed per week: " + data.trend.joinToString { "${it.done}" }
        )
        Muted("Reviews passed per week: " + data.trend.joinToString(" · ") { "${it.done}" })
    }
    Section("Reset rate per rung") {
        data.resetRatePercent.forEachIndexed { index, percent ->
            BarRow("R${index + 1}", (percent ?: 0) / 100f, percentText(percent))
        }
        Muted("Lapses as a share of all reviews from that rung.")
    }
}

@Composable
private fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    LedgerCard {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (title != null) SectionLabel(title)
            content()
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun percentText(percent: Int?): String = percent?.let { "$it%" } ?: "—"
