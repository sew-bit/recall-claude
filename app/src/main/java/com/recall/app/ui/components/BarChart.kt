package com.recall.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable

data class BarItem(val label: String, val value: Int)

@Composable
fun BarChart(items: List<BarItem>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        items.forEach { item ->
            Bar(item.label, item.value)
        }
    }
}