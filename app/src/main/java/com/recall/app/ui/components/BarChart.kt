package com.recall.app.ui.components

import androidx.compose.runtime.Composable

/** A single bar of a [BarChart]: its caption and its figure. */
data class BarItem(val label: String, val value: Int)

/** Vertical bars with a label and figure under each. */
@Composable
fun BarChart(items: List<BarItem>) {
    if (items.isEmpty()) return
    ColumnChart(
        labels = items.map { it.label },
        values = items.map { it.value }
    )
}
