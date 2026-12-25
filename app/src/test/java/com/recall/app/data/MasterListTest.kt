package com.recall.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MasterListTest {
    @Test
    fun linesAreTrimmedAndBlanksIgnored() {
        val plan = MasterList.plan("  Asthma \r\n\n\t\nHeart   failure\n", emptyList())

        assertEquals(listOf("Asthma", "Heart failure"), plan.added)
        assertEquals(emptyList<String>(), plan.skipped)
    }

    @Test
    fun duplicatesIgnoreCaseAndSpacingAndAreReported() {
        val plan = MasterList.plan("asthma\nCOPD\ncopd\nGout", listOf("Asthma "))

        assertEquals(listOf("COPD", "Gout"), plan.added)
        assertEquals(listOf("asthma", "copd"), plan.skipped)
    }
}
