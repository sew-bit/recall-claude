package com.recall.app.data

/** Parsing for the Master List: one topic per line. */
object MasterList {
    /** [added] keeps the pasted order; [skipped] are lines already present or repeated. */
    data class Plan(val added: List<String>, val skipped: List<String>)

    private val SPACES = Regex("\\s+")

    fun clean(line: String): String = line.replace(SPACES, " ").trim()

    /** Titles match ignoring case and extra spaces. [existing] is the target system's titles. */
    fun plan(text: String, existing: Collection<String>): Plan {
        val seen = existing.mapTo(HashSet()) { clean(it).lowercase() }
        val (added, skipped) = text.split('\n')
            .map(::clean)
            .filter { it.isNotEmpty() }
            .partition { seen.add(it.lowercase()) }
        return Plan(added, skipped)
    }
}
