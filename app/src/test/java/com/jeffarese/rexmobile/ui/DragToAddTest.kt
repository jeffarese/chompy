package com.jeffarese.rexmobile.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dragging Home's "+" onto a session: which one the finger is over, and when the list scrolls under it. */
class DragToAddTest {
    private fun spot(id: String, top: Float, bottom: Float) = DropSpot(id, Drop.Tab("h", id, id), Rect(0f, top, 100f, bottom))
    private val spots = listOf(spot("a", 100f, 200f), spot("b", 220f, 300f))

    private fun at(y: Float) = spotAt(y, spots, reach = 12f)?.id

    @Test
    fun aGapBelongsToTheNearerRow() {
        assertEquals("a", at(150f))
        assertEquals("b", at(220f))
        assertEquals("a", at(205f))
        assertEquals("b", at(214f))
    }

    @Test
    fun beyondReachIsNothing() {
        assertEquals("a", at(90f))
        assertNull(at(80f))
        assertNull(at(320f))
        assertNull(spotAt(150f, emptyList(), 12f))
    }

    @Test
    fun scrollsNearTheEdgesOnlyAndFasterCloserIn() {
        fun speed(y: Float) = edgeScroll(y, top = 100f, bottom = 1100f, zone = 100f)
        assertEquals(0f, speed(600f), 0f)
        assertEquals(-0.5f, speed(150f), 0.001f)
        assertEquals(0.5f, speed(1050f), 0.001f)
        assertTrue(speed(1090f) > speed(1050f))
        assertEquals("past the edge is full speed", 1f, speed(1500f), 0f)
        assertEquals(-1f, speed(0f), 0f)
        assertEquals(0f, edgeScroll(0f, 100f, 1100f, zone = 0f), 0f)
    }
}
