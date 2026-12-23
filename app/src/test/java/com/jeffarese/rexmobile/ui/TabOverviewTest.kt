package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tab overview: a page for each session with tabs, and a card for each tab. */
class TabOverviewTest {
    private fun host(id: String) = HostConfig(id = id, label = id.uppercase(), url = "https://$id.example")

    private fun window(id: String, vararg blocks: String, focused: String? = null) =
        WindowView(id, focusedBlockId = focused, layers = listOf(Layer(blocks = blocks.map { BlockInfo(it) })))

    private fun state(vararg sessions: Pair<String, List<WindowView>>, blocks: Map<String, BlockMeta> = emptyMap()) = HostState(
        sessions = sessions.map { SessionSummary(it.first, label = it.first) },
        views = sessions.associate { (id, w) -> id to SessionView(sessionId = id, windows = w) },
        blocks = blocks,
    )

    @Test
    fun aPageForEachSessionThatHasTabs() {
        val pages = overviewPages(
            listOf(
                host("h1") to state("s1" to listOf(window("w1", "a"), window("w2", "b", "c")), "empty" to emptyList()),
                host("h2") to state("s1" to listOf(window("w3", "d"))),
            ),
        )
        assertEquals(listOf("h1/s1", "h2/s1"), pages.map { it.key })
        assertEquals(listOf("w1", "w2"), pages[0].tabs.map { it.target.windowId })
        assertEquals(listOf(1, 2), pages[0].tabs.map { it.panes })
    }

    @Test
    fun theTabOnShowOpensThePaneOnShow() {
        val hosts = listOf(host("h") to state("s" to listOf(window("w", "a", "b", focused = "a"))))
        val here = Target("h", "s", "w", "b")
        assertEquals("a", overviewPages(hosts).single().tabs.single().target.blockId)
        assertEquals(here, overviewPages(hosts, here).single().tabs.single().target)
        assertEquals("another host's tab isn't this one", "a", overviewPages(hosts, here.copy(hostId = "x")).single().tabs.single().target.blockId)
    }

    @Test
    fun aCardSaysWhatItsAgentIsDoing() {
        val blocks = mapOf(
            "a" to BlockMeta("s", statuses = listOf(ProgramStatus(state = "blocked", kind = "question"))),
            "b" to BlockMeta("s", unseen = true),
        )
        val tabs = overviewPages(listOf(host("h") to state("s" to listOf(window("w1", "a"), window("w2", "b")), blocks = blocks))).single().tabs
        assertEquals(listOf(BoardGroup.NEEDS_YOU, null), tabs.map { it.group })
        assertEquals(listOf(false, true), tabs.map { it.unseen })
    }

    @Test
    fun cardsGetSmallerAsTheyGetMore() {
        assertEquals(listOf(1, 2, 2, 3, 3), listOf(1, 2, 4, 5, 12).map { overviewColumns(it, wide = false) })
        assertTrue(overviewColumns(12, wide = true) > overviewColumns(12, wide = false))
    }

    @Test
    fun aPictureEndsWithTheLastRowInUse() {
        assertEquals("all of it fits", 0, thumbTopRow(rows = 40, lastRow = 10, fits = 30))
        assertEquals(9, thumbTopRow(rows = 40, lastRow = 38, fits = 30))
        assertEquals(0, thumbTopRow(rows = 0, lastRow = -1, fits = 30))
    }
}
