package com.recall.app.ui

object Labels {
    /** Only in the Master list so far: reading has not begun. */
    const val NOT_STARTED = "Not started"
    /** Being read; Day 0 not finished. */
    const val STARTED = "Started"
    const val QUICK = "Quick"

    fun subtopics(count: Int): String = if (count == 1) "1 subtopic" else "$count subtopics"
}
