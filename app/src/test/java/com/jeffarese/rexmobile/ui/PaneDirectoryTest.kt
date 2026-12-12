package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.PaneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneDirectoryTest {
    private fun splitState(): HostState {
        val panes = listOf(BlockInfo("left"), BlockInfo("right"), BlockInfo("ended"))
        val window = WindowView("w", label = "Release", focusedBlockId = "left", layers = listOf(Layer(blocks = panes)))
        return HostState(
            status = ConnStatus.ONLINE,
            views = mapOf("s" to SessionView(sessionId = "s", label = "Work", windows = listOf(window, window))),
            blocks = mapOf(
                "left" to BlockMeta("s", title = "API logs", pwd = "/srv/api", process = "zsh"),
                "right" to BlockMeta(
                    "s", pwd = "file://local/Users/alex/Mobile%20project",
                    statuses = listOf(ProgramStatus(state = "blocked", title = "Sync offline", msg = "Resolve conflicts", app = "codex")),
                ),
                "ended" to BlockMeta("s", exited = true),
            ),
        )
    }

    @Test
    fun wordsMatchAcrossTheRightHostAndPaneInASplit() {
        val rows = paneRows("a", "Studio", splitState())
        assertEquals(2, rows.size)
        val match = rows.single { it.matches(searchWords("  STUDIO work   mobile conflict   ")) }
        assertEquals(Target("a", "s", "w", "right"), match.target)
        assertTrue(match.matches(searchWords("needs you CODEX offline")))
        assertFalse(match.matches(searchWords("offline api")))
        assertFalse(match.matches(searchWords("laptop")))
        assertEquals("left", rows.single { it.matches(searchWords("logs")) }.id.blockId)
    }

    @Test
    fun recentPanesUseLiveLabelsAndKeepHostsSeparate() {
        val state = splitState()
        val rows = paneRows("a", "Studio", state) + paneRows("b", "Laptop", state.copy(status = ConnStatus.IDLE))
        val recent = recentRows(rows, listOf(PaneId("old", "left"), PaneId("b", "left"), PaneId("a", "left")))
        assertEquals(listOf("Laptop", "Studio"), recent.map { it.machine })
        assertFalse(recent.first().online)
        assertTrue(recent.last().online)
        assertTrue(recentRows(rows, emptyList()).isEmpty())
    }
}
