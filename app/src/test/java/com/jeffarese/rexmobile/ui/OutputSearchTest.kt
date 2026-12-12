package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputSearchTest {
    @Test
    fun resultsAreLiteralNewestFirstAndCountEachLineOnce() {
        val log = OutputSnapshot(listOf("  [WARN] Timeout 1", "", "ok", "timeout timeout", "done"))
        assertEquals(listOf(3, 0), log.find("TIMEout"))
        assertEquals(listOf(0), log.find("[warn]"))
        assertEquals(emptyList<Int>(), log.find(".*"))
        assertEquals(listOf(4, 3, 2, 0), log.find(""))
        assertTrue(OutputSnapshot(emptyList()).find("").isEmpty())
    }

    @Test
    fun theMatchStaysVisibleAndTheFullLineStaysIntact() {
        val line = "🚀".repeat(1_000) + " timeout after 5000ms"
        val log = OutputSnapshot(listOf(line))
        val preview = log.preview(0, "TIMEOUT")
        assertTrue(preview.contains("timeout after 5000ms"))
        assertTrue(preview.startsWith("…"))
        assertFalse(preview[1].isLowSurrogate())
        assertEquals(line, log.lines[0])
        assertEquals(" leading spaces", OutputSnapshot(listOf(" leading spaces")).preview(0, ""))
    }
}
