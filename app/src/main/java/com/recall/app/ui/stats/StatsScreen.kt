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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.data.StatsCalculator
import com.recall.app.data.StatsData
import com.recall.app.data.StatsRange
import com.recall.app.ui.components.BarChart
import com.recall.app.ui.components.BarItem
import com.recall.app.ui.components.BarRow
import com.recall.app.ui.components.Heatmap
import com.recall.app.ui.components.LedgerCard
import com.recall.app.ui.components.LedgerLine
import com.recall.app.ui.components.LineChart
import com.recall.app.ui.components.ProgressBar
import com.recall.app.ui.components.SectionLabel
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

private val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

/** A: four headline figures. B: adds the workload ahead. C: everything. */
private val TIERS = listOf("A", "B", "C")

@Composable
fun StatsScreen(viewModel: StatsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val message by viewModel.exportMessage.collectAsState()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.exportCsv(uri, resolver) }
    var tier by rememberSaveable { mutableStateOf("C") }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDay()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TierPicker(tier) { tier = it }
            RangePicker(state.range, viewModel::setRange)
        }
        HorizontalDivider()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val data = state.data ?: return@Column
            if (tier == "A") {
                Headlines(data)
                return@Column
            }
            Progress(data)
            Metrics(data)
            if (tier == "B") {
                Forecast(data)
                return@Column
            }
            Stages(data)
            PerSystem(data)
            Details(data)
            OutlinedButton(
                onClick = { pickFolder.launch(null) },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Export CSV") }
            message?.let { Text(it) }
        }
    }
}

@Composable
private fun TierPicker(selected: String, onSelect: (String) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        TIERS.forEach { tier ->
            Segment(
                label = "Tier $tier",
                selected = tier == selected,
                fill = MaterialTheme.colorScheme.outlineVariant,
                text = MaterialTheme.colorScheme.onSurface,
                onClick = { onSelect(tier) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RangePicker(selected: StatsRange, onSelect: (StatsRange) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatsRange.values().forEach { range ->
            Segment(
                label = when (range) {
                    StatsRange.TODAY -> "Today"
                    StatsRange.WEEK -> "This Week"
                    StatsRange.MONTH -> "This Month"
                },
                selected = range == selected,
                fill = RecallColors.Progress,
                text = MaterialTheme.colorScheme.background,
                onClick = { onSelect(range) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun Segment(
    label: String,
    selected: Boolean,
    fill: Color,
    text: Color,
    onClick: () -> Unit,
    modifier: Modifier
) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) fill else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .heightIn(min = 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) text else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Headlines(data: StatsData) {
    val cards = listOf(
        Triple("Completion", percentText(StatsCalculator.percent(data.done, data.planned)), RecallColors.Progress),
        Triple("On-time rate", percentText(data.onTimePercent), MaterialTheme.colorScheme.onSurface),
        Triple("Overdue now", "${data.overdueNow}", RecallColors.Overdue),
        Triple("New on Day 0", "${data.newStarted}", MaterialTheme.colorScheme.onSurface)
    )
    cards.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (label, value, color) ->
                LedgerCard(Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        SectionLabel(label, color = RecallColors.Faint)
                        Text(value, style = monoStyle(26f, FontWeight.SemiBold), color = color)
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(data: StatsData) {
    val percent = StatsCalculator.percent(data.done, data.planned)
    Card {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Planned ${data.planned} · Done ${data.done}",
                style = monoStyle(11.5f),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                percentText(percent),
                style = monoStyle(11.5f, FontWeight.SemiBold),
                color = RecallColors.Progress
            )
        }
        ProgressBar((percent ?: 0) / 100f, RecallColors.Progress)
    }
}

@Composable
private fun Metrics(data: StatsData) {
    LedgerCard {
        LedgerLine("On-time rate", percentText(data.onTimePercent))
        HorizontalDivider()
        LedgerLine(
            "Avg lateness",
            data.avgLatenessDays?.let { String.format(Locale.ENGLISH, "%.1fd", it) } ?: "—"
        )
        HorizontalDivider()
        LedgerLine("Overdue now", "${data.overdueNow}", RecallColors.Overdue)
        HorizontalDivider()
        LedgerLine("New on Day 0", "${data.newStarted}")
    }
}

@Composable
private fun Forecast(data: StatsData) {
    Card("Next 7 days") {
        BarChart(data.forecast.map { BarItem(weekday.format(it.date), it.total) })
        Caption("Today includes overdue items. Future reviews are not simulated.")
    }
}

@Composable
private fun Stages(data: StatsData) {
    val max = (data.stageCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    Card("Rung distribution") {
        data.stageCounts.forEachIndexed { index, count ->
            BarRow("R${index + 1}", count.toFloat() / max, "$count")
        }
    }
}

@Composable
private fun PerSystem(data: StatsData) {
    Card("Per-system completion") {
        if (data.perSystem.isEmpty()) Caption("Nothing planned or done in this range.")
        data.perSystem.forEach { system ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(system.systemName, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${system.done}/${system.planned}",
                    style = monoStyle(11f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ProgressBar(system.done.toFloat() / system.planned, RecallColors.Progress)
        }
    }
}

@Composable
private fun Details(data: StatsData) {
    Card("12-week activity") {
        Heatmap(
            values = data.heatmap.map { it.done },
            description = "Done per day, last 84 days, total ${data.heatmap.sumOf { it.done }}"
        )
        Caption("Each column is 7 days. Bottom right is today.")
    }
    Forecast(data)
    Card("30-day coverage") {
        Text(percentText(data.coverage30dPercent), style = monoStyle(20f, FontWeight.SemiBold))
    }
    Card("8-week trend") {
        LineChart(
            values = data.trend.map { it.done },
            description = "Done per week: " + data.trend.joinToString { "${it.done}" }
        )
    }
    Card("Reset rate per rung") {
        data.resetRatePercent.forEachIndexed { index, rate ->
            BarRow("R${index + 1}", (rate ?: 0) / 100f, percentText(rate))
        }
        Caption("Share of reviews at each rung that lapsed and dropped two rungs.")
    }
}

@Composable
private fun Card(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    LedgerCard {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title?.let { SectionLabel(it) }
            content()
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun percentText(value: Int?): String = value?.let { "$it%" } ?: "—"
