package com.jeffarese.rexmobile.terminal.view

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.ceil

/**
 * The PNG images Codex sends with the Kitty graphics protocol are decoded by Android, and drawn over the cells they
 * cover, scaled from the server's cells to the view's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TerminalImagesTest {
    private val columns = 20
    private val rows = 6
    private val term = TestSession(columns, rows)
    private val renderer = TerminalRenderer(28, Typeface.MONOSPACE)

    @Test
    fun aPngIsDecodedAndDrawnOverItsCells() {
        // 8 by 4 pixels, green but for a blue top-left pixel.
        val png = Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888).run {
            eraseColor(Color.GREEN)
            setPixel(0, 0, Color.BLUE)
            ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        term.print("\u001b[2;3H" + kitty("a=T,f=100,i=9,c=4,r=2,C=1,q=2", png) + "text")
        val e = term.emulator
        assertEquals(8L shl 32 or 4L, e.getImageSize(9))
        val argb = IntArray(32)
        assertNotEquals(0L, e.readImagePixels(9, argb))
        assertEquals(Color.BLUE, argb[0])
        assertEquals(Color.GREEN, argb[31])

        val frame = draw()
        val cell = renderer.mFontWidth
        val line = renderer.mFontLineSpacing
        val top = renderer.mFontLineSpacingAndAscent
        // Columns 2 to 5 of rows 1 and 2.
        assertEquals("the image's middle", Color.GREEN, frame.getPixel((4 * cell).toInt(), top + 2 * line))
        assertEquals("its bottom-right corner", Color.GREEN, frame.getPixel((6 * cell).toInt() - 2, top + 3 * line - 2))
        assertNotEquals("right of it", Color.GREEN, frame.getPixel((6 * cell).toInt() + 2, top + 2 * line))
        assertNotEquals("under it", Color.GREEN, frame.getPixel((4 * cell).toInt(), top + 3 * line + 2))
    }

    @Test
    fun anImageThatIsNotAPngIsNotDecoded() {
        val gif = "GIF89a".toByteArray() + ByteArray(32)
        term.print(kitty("a=T,f=100,i=4,q=2", gif))
        assertEquals(0L, term.emulator.getImageSize(4))
    }

    @Test
    fun anImageInHistoryIsDrawnWhenScrolledTo() {
        term.print(kitty("a=T,f=32,s=1,v=1,i=5,c=2,r=1,C=1,q=2", byteArrayOf(0, 0, 0xff.toByte(), 0xff.toByte())))
        term.printLines(0, 20)
        val frame = draw(topRow = -term.history)
        val top = renderer.mFontLineSpacingAndAscent
        assertEquals(Color.BLUE, frame.getPixel(renderer.mFontWidth.toInt(), top + renderer.mFontLineSpacing / 2))
        assertEquals("its bitmap is kept for the next frame", 1, renderer.mImages.bitmapsKept())
        renderer.dropRows()
        assertEquals(0, renderer.mImages.bitmapsKept())
    }

    private fun draw(topRow: Int = 0): Bitmap {
        val width = ceil(columns * renderer.mFontWidth).toInt()
        val height = renderer.mFontLineSpacingAndAscent + rows * renderer.mFontLineSpacing
        val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderer.render(term.emulator, Canvas(frame), topRow, -1, -1, -1, -1)
        return frame
    }

    private fun kitty(control: String, payload: ByteArray) =
        "\u001b_G$control;${Base64.getEncoder().encodeToString(payload)}\u001b\\"
}
