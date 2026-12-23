package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.LayoutNode
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Swiping the terminal sideways: how it follows the finger, and what letting go does. */
class PaneSwipeTest {
    private val between = SwipeRoom(previous = true, next = true, add = true)
    private val last = SwipeRoom(previous = true, next = false, add = true)
    private val wall = SwipeRoom(previous = false, next = false, add = false)

    private fun end(dx: Float, room: SwipeRoom, velocity: Float = 0f) = swipeEnd(dx, velocity, width = 1000f, flick = 500f, room)

    @Test
    fun followsTheFingerToANeighbourAndResistsWithoutOne() {
        assertEquals(-200f, swipeOffset(-200f, between), 0f)
        assertEquals(200f, swipeOffset(200f, between), 0f)
        assertTrue(-swipeOffset(-200f, last) in 1f..199f)
        assertTrue("a wall gives less than a new pane's room", swipeOffset(-200f, wall) > swipeOffset(-200f, last))
        assertTrue(swipeOffset(200f, wall) in 1f..100f)
    }

    @Test
    fun aLongDragOrAFlickMovesOn() {
        assertEquals(SwipeEnd.NEXT, end(-300f, between))
        assertEquals(SwipeEnd.PREVIOUS, end(300f, between))
        assertEquals(SwipeEnd.STAY, end(-200f, between))
        assertEquals(SwipeEnd.NEXT, end(-60f, between, velocity = -900f))
        assertEquals(SwipeEnd.PREVIOUS, end(60f, between, velocity = 900f))
    }

    @Test
    fun aFlickBackCallsItOff() {
        assertEquals(SwipeEnd.STAY, end(-600f, between, velocity = 900f))
        assertEquals(SwipeEnd.STAY, end(600f, between, velocity = -900f))
        assertEquals(SwipeEnd.STAY, end(-600f, last, velocity = 900f))
    }

    @Test
    fun onlyALongPullPastTheLastPaneAddsOne() {
        assertEquals(SwipeEnd.ADD, end(-450f, last))
        assertEquals(SwipeEnd.STAY, end(-350f, last))
        assertEquals("a flick doesn't start a shell", SwipeEnd.STAY, end(-100f, last, velocity = -3000f))
        assertEquals("a neighbour comes first", SwipeEnd.NEXT, end(-450f, between))
        assertEquals(SwipeEnd.STAY, end(-900f, wall))
        assertTrue(addArmed(-450f, 1000f, last))
        assertFalse(addArmed(-450f, 1000f, between))
        assertFalse(addArmed(-450f, 0f, last))
    }

    /** [blocks] side by side, as Rex lays a tab out. */
    private fun window(id: String, vararg blocks: String): WindowView {
        val panes = blocks.mapIndexed { i, b -> LayoutNode(listOf(i.toDouble() / blocks.size, 0.0, 1.0 / blocks.size, 1.0), b) }
        val layout = panes.reduceRight { pane, rest -> LayoutNode(split = LayoutNode.Split(before = pane, after = rest)) }
        return WindowView(id, layers = listOf(Layer(layout = layout, blocks = blocks.map { BlockInfo(it) })))
    }

    private val windows = listOf(window("w1", "a"), window("w2", "b", "c"), window("w3", "d", "e"))

    private fun beside(window: String, block: String?, splits: Boolean) =
        swipeNeighbours("h", "s", windows, window, block, splits).let { (p, n) -> p?.blockId to n?.blockId }

    @Test
    fun staysInTheTabWhereTabsAreSplit() {
        assertEquals(null to "c", beside("w2", "b", splits = true))
        assertEquals("b" to null, beside("w2", "c", splits = true))
        assertEquals(null to null, beside("w1", "a", splits = true))
    }

    @Test
    fun goesOnlyToTerminalsWithOrWithoutALayout() {
        val blocks = listOf(BlockInfo("a"), BlockInfo("tour", creatorName = "walkthrough"), BlockInfo("b"))
        val row = LayoutNode(split = LayoutNode.Split(before = LayoutNode(blockId = "b"), after = LayoutNode(split = LayoutNode.Split(before = LayoutNode(blockId = "tour"), after = LayoutNode(blockId = "a")))))
        fun next(layout: LayoutNode?, block: String) =
            swipeNeighbours("h", "s", listOf(WindowView("w", layers = listOf(Layer(layout = layout, blocks = blocks)))), "w", block, splits = true).second?.blockId
        assertEquals("b", next(null, "a"))
        assertEquals("a", next(row, "b"))
        assertEquals(null, next(row, "a"))
    }

    @Test
    fun goesOnToTheTabsBesideWhereTheyAreNot() {
        assertEquals("a" to "c", beside("w2", "b", splits = false))
        assertEquals("b" to "d", beside("w2", "c", splits = false))
        assertEquals(null to "b", beside("w1", "a", splits = false))
        assertEquals(Target("h", "s", "w3", "d"), swipeNeighbours("h", "s", windows, "w2", "c", splits = false).second)
    }

    @Test
    fun knowsNoNeighboursOfAPaneThatIsGone() {
        assertEquals(null to null, beside("w2", "gone", splits = false))
        assertEquals(null to null, beside("gone", "a", splits = false))
        assertEquals(null to null, beside("w2", null, splits = false))
    }
}
