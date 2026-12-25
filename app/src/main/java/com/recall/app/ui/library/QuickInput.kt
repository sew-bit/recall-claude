package com.recall.app.ui.library

/** [lines] were ended by Enter (or pasted whole); [rest] is still being typed. */
data class QuickInput(val lines: List<String>, val rest: String)

fun splitQuickInput(value: String): QuickInput {
    val parts = value.split('\n')
    return QuickInput(parts.dropLast(1).filter { it.isNotBlank() }, parts.last())
}
