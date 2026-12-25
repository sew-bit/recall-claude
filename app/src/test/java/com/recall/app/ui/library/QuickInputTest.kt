package com.recall.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickInputTest {
    @Test
    fun enterSubmitsAndKeepsTheRest() {
        assertEquals(QuickInput(emptyList(), "Gou"), splitQuickInput("Gou"))
        assertEquals(QuickInput(listOf("Gout"), ""), splitQuickInput("Gout\n"))
        assertEquals(QuickInput(listOf("Gout", "Lupus"), "SL"), splitQuickInput("Gout\n\nLupus\nSL"))
        assertEquals(QuickInput(emptyList(), ""), splitQuickInput("\n"))
    }
}
