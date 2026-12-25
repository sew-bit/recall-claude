package com.recall.app.ui

object Labels {
    /**
     * Shown for a topic that has not had Day 0. The code calls it a draft, and the database
     * stores no name for it at all (`activated_on` is NULL).
     */
    const val UNSCHEDULED = "Started"
    const val QUICK = "Quick"

    fun subtopics(count: Int): String = if (count == 1) "1 subtopic" else "$count subtopics"
}
