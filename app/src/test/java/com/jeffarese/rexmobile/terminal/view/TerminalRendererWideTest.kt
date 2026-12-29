package com.jeffarese.rexmobile.terminal.view

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A wide character narrower than its two cells, as CJK is beside most mono fonts, keeps its shape in the middle of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TerminalRendererWideTest {
    private val renderer = TerminalRenderer(28, Typeface.MONOSPACE)
    private val cell = renderer.fontWidth

    /** What is drawn, and where, with the horizontal scale it is drawn at. */
    private class Recorder : Canvas(Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)) {
        data class Text(val text: String, val x: Float, val width: Float, val underlined: Boolean)
        val texts = mutableListOf<Text>()
        val scales = mutableListOf<Float>()

        override fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, paint: Paint) {
            texts += Text(String(text, index, count), x, paint.measureText(text, index, count), paint.isUnderlineText)
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            texts += Text(text, x, paint.measureText(text), paint.isUnderlineText)
        }

        override fun scale(sx: Float, sy: Float) {
            scales += sx
        }
    }

    private fun draw(output: String): Recorder {
        val term = TestSession(10, 2)
        term.print("\u001b[?25l$output")
        return Recorder().also { renderer.render(term.emulator, it, 0, 0, -1, -1, -1, -1) }
    }

    @Test
    fun aNarrowerWideCharacterIsCenteredAndNotStretched() {
        val drawn = draw("a漢b")
        val wide = drawn.texts.single { it.text == "漢" }
        assertTrue("the test needs a glyph narrower than two cells", wide.width < 2 * cell - 1)
        assertEquals(emptyList<Float>(), drawn.scales)
        assertEquals("centered in cells 1 and 2", 2 * cell, wide.x + wide.width / 2, 0.01f)
        assertEquals("what follows stays on the grid", 3 * cell, drawn.texts.single { it.text.startsWith("b") }.x, 0.01f)
    }

    @Test
    fun aWiderCharacterIsStillSqueezedIntoItsCells() {
        val drawn = draw("ab\uD83D\uDE42")
        val wide = drawn.texts.single { it.text == "\uD83D\uDE42" }
        assertTrue("the test needs a glyph wider than two cells", wide.width > 2 * cell)
        val scale = drawn.scales.single()
        assertEquals(2 * cell, wide.width * scale, 0.01f)
        assertEquals("starts at cell 2", 2 * cell, wide.x * scale, 0.01f)
    }

    @Test
    fun itsUnderlineSpansBothCells() {
        val line = draw("\u001b[4m漢字").texts.filter { it.underlined }
        assertEquals(listOf(0f, 2 * cell), line.map { it.x })
        for (part in line) assertEquals(2 * cell, part.width, 0.01f)
    }
}
