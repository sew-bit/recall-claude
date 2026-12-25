package com.recall.app.ui.stats

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.data.StatsData
import com.recall.app.data.StatsRange
import com.recall.app.data.StatsCalculator
import com.recall.app.scheduler.Ladder
import com.recall.app.ui.components.BarChart
import com.recall.app.ui.components.BarItem
import com.recall.app.ui.components.Heatmap
import com.recall.app.ui.components.ProgressBar
import java.time.format.DateTimeFormatter
import java.util.Locale

private val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val weekStart: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M", Locale.ENGLISH)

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RangePicker(state.range, viewModel::setRange)

        val data = state.data ?: return@Column
        Summary(data)

        TextButton(onClick = viewModel::toggleDetails) {
            Text(if (state.detailsExpanded) "Hide details" else "Show details")
        }
        if (state.detailsExpanded) Details(data)

        OutlinedButton(onClick = { pickFolder.launch(null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Export CSV")
        }
        message?.let { Text(it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangePicker(selected: StatsRange, onSelect: (StatsRange) -> Unit) {
    val ranges = StatsRange.values()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ranges.forEachIndexed { index, range ->
            SegmentedButton(
                selected = range == selected,
                onClick = { onSelect(range) },
                shape = SegmentedButtonDefaults.itemShape(index, ranges.size)
            ) {
                Text(
                    when (range) {
                        StatsRange.TODAY -> "Today"
                        StatsRange.WEEK -> "This Week"
                        StatsRange.MONTH -> "This Month"
                    }
                )
            }
        }
    }
}

@Composable
private fun Summary(data: StatsData) {
    val percent = StatsCalculator.percent(data.done, data.planned)
    Text(
        "Planned ${data.planned} · Done ${data.done} · ${percentText(percent)}",
        style = MaterialTheme.typography.titleMedium
    )
    ProgressBar((percent ?: 0) / 100f, MaterialTheme.colorScheme.onSurface)
    Fact("On time", percentText(data.onTimePercent))
    Fact(
        "Average lateness",
        data.avgLatenessDays?.let { String.format(Locale.ENGLISH, "%.1f days", it) } ?: "—"
    )
    Fact("Overdue now", "${data.overdueNow}")
    Fact("New on Day 0", "${data.newStarted}")

    Title("Stages")
    BarChart(
        data.stageCounts.mapIndexed { index, count ->
            BarItem("S${index + 1} +${Ladder.intervalFor(index + 1)}d", count)
        }
    )

    Title("Per system")
    if (data.perSystem.isEmpty()) Caption("Nothing planned or done in this range.")
    data.perSystem.forEach { system ->
        Fact(system.systemName, "${system.done}/${system.planned}")
        ProgressBar(system.done.toFloat() / system.planned, MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Details(data: StatsData) {
    Title("Last 12 weeks")
    Heatmap(
        values = data.heatmap.map { it.done },
        description = "Done per day, last 84 days, total ${data.heatmap.sumOf { it.done }}"
    )
    Caption("Each column is 7 days. Bottom right is today.")

    Title("Next 7 days")
    BarChart(data.forecast.map { BarItem(weekday.format(it.date), it.total) })
    Caption("Today includes overdue items. Future reviews are not simulated.")

    Title("Coverage, 30 days")
    Text(percentText(data.coverage30dPercent))

    Title("8-week trend")
    BarChart(data.trend.map { BarItem(weekStart.format(it.weekStart), it.done) })

    Title("Reset rate per stage")
    data.resetRatePercent.forEachIndexed { index, rate ->
        Fact("Stage ${index + 1}", percentText(rate))
    }
    Caption("% of reviews at that stage reset back to Stage 1 instead of advancing")
}

@Composable
private fun Title(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Text(value)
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
