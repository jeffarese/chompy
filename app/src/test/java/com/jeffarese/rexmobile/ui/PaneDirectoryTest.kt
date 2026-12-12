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
import org.junit.Assert.assertNull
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

    @Test fun delayedLaunchDoesNotBorrowTheFirstWindowOrAnUnrelatedFocusedPane() {
        val state = splitState()
        val request = Target("phone", "s", "term:new", "new")
        assertNull(request.resolveIn("phone", state))
        assertNull(request.copy(windowId = "w").resolveIn("phone", state))
        assertNull(request.copy(blockId = null).resolveIn("phone", state))
        assertNull(request.resolveIn("phone", HostState(status = ConnStatus.ONLINE)))
        val created = WindowView("term:new", layers = listOf(Layer(blocks = listOf(BlockInfo("new")))))
        val view = state.views.getValue("s")
        val later = state.copy(views = mapOf("s" to view.copy(windows = view.windows.orEmpty() + created)))
        assertEquals(request, request.resolveIn("phone", later))
        assertEquals(request, request.copy(blockId = null).resolveIn("phone", later))
    }

    @Test fun launchFollowsTheReturnedAddressIntoItsActualSpaceAndSplit() {
        val target = Target("studio", "outside", "term:right", "right")
        val state = splitState()
        val expected = Target("studio", "s", "w", "right")
        assertEquals(expected, target.resolveIn("studio", state))
        assertEquals(expected, target.copy(sessionId = "s").resolveIn("studio", state))
        assertNull(target.resolveIn("different-host", state))
        assertNull(target.copy(blockId = "laptop/right").resolveIn("studio", state))
        assertNull(target.copy(blockId = null).resolveIn("studio", state))
    }

    @Test fun aRowOpensThePaneItNamesAndStaysThereWhenDesktopFocusChanges() {
        val state = splitState()
        val window = state.views.getValue("s").windows!!.first()
        val clicked = window.listTarget("a", "s", state.blocks)
        assertEquals("right", clicked.blockId)
        val changed = window.copy(zoomedBlockId = "left", focusedBlockId = "left")
        val updated = state.copy(
            views = mapOf("s" to SessionView(windows = listOf(changed))),
            blocks = mapOf("left" to BlockMeta("s"), "right" to BlockMeta("s")),
        )
        assertEquals(clicked, clicked.resolveIn("a", updated))
        assertEquals("left", changed.listTarget("a", "s", updated.blocks).blockId)
    }

    @Test fun aRemovedPaneNeverTurnsIntoItsSplitNeighbourOrAReusedTab() {
        val clicked = Target("a", "s", "w", "right")
        val remaining = WindowView("w", layers = listOf(Layer(blocks = listOf(BlockInfo("left")))))
        val next = splitState().copy(views = mapOf("s" to SessionView(windows = listOf(remaining))))
        assertNull(clicked.resolveIn("a", next))
        assertEquals("left", clicked.copy(blockId = null).resolveIn("a", next)?.blockId)
    }
}
