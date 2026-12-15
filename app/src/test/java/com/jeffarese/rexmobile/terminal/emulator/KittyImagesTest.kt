package com.jeffarese.rexmobile.terminal.emulator

import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_COLUMN
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_COLUMNS
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_FIELDS
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_GENERATION
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_HEIGHT
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_ID
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_LAYER
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_LAYER_ABOVE_TEXT
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_LAYER_BELOW_TEXT
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_ROW
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_ROWS
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_SOURCE_HEIGHT
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_SOURCE_WIDTH
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator.IMAGE_WIDTH
import com.jeffarese.rexmobile.terminal.view.TestSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Pictures programs show with the Kitty graphics protocol, as Codex shows them: libghostty-vt keeps them, and the
 * emulator lists where each goes, on the screen and in history, with its pixels for the view to draw. The PNG images
 * Codex sends, decoded by Android, are in TerminalImagesTest.
 */
class KittyImagesTest {

    @Test
    fun anImageIsListedOverTheCellsItCovers() {
        val term = TestSession(40, 12)
        term.print("ab" + place(7, RED_AND_SEE_THROUGH, columns = 4, rows = 2))
        val e = term.emulator
        assertEquals("a desktop terminal's cell, as the server gave none", 10 to 20, e.cellWidthPixels to e.cellHeightPixels)

        val image = images(e, 0, 12).single()
        assertEquals(7L, image[IMAGE_ID])
        assertEquals(IMAGE_LAYER_ABOVE_TEXT.toLong(), image[IMAGE_LAYER])
        assertEquals(2L to 0L, image[IMAGE_COLUMN] to image[IMAGE_ROW])
        assertEquals(4L to 2L, image[IMAGE_COLUMNS] to image[IMAGE_ROWS])
        assertEquals("sized to its cells, in the terminal's pixels", 40L to 40L, image[IMAGE_WIDTH] to image[IMAGE_HEIGHT])
        assertEquals(4L to 2L, image[IMAGE_SOURCE_WIDTH] to image[IMAGE_SOURCE_HEIGHT])
        assertEquals("ab", term.text(0, 1).single())
        assertTrue("rows under it list nothing", images(e, 2, 10).isEmpty())

        assertEquals(4L shl 32 or 2L, e.getImageSize(7))
        val argb = IntArray(8)
        assertEquals(image[IMAGE_GENERATION], e.readImagePixels(7, argb))
        assertArrayEquals(RED_AND_SEE_THROUGH_ARGB, argb)
        assertEquals("no such image", 0L, e.getImageSize(8))
        assertEquals("nothing animates", -1L, e.animateImages(1000))
    }

    @Test
    fun aNewVersionOfAnImageHasANewGeneration() {
        val term = TestSession(40, 12)
        term.print(place(7, RED_AND_SEE_THROUGH, columns = 4, rows = 2))
        val before = images(term.emulator, 0, 12).single()[IMAGE_GENERATION]
        term.print("\u001b[H" + place(7, ByteArray(32) { 0x7f }, columns = 4, rows = 2))
        val after = images(term.emulator, 0, 12).single()[IMAGE_GENERATION]
        assertNotEquals(before, after)
        val argb = IntArray(8)
        assertEquals(after, term.emulator.readImagePixels(7, argb))
        assertEquals(0x7f7f7f7f, argb[0])
    }

    @Test
    fun anAnimatedImageMovesOnToItsNextFrameWhenItIsDue() {
        val term = TestSession(40, 12)
        val e = term.emulator
        term.print(place(7, RED_AND_SEE_THROUGH, columns = 4, rows = 2))
        // A second frame, all blue, then the animation started, each frame showing for 100 ms, looping.
        term.print("\u001b_Ga=f,i=7,f=32,s=4,v=2,z=100,q=2;${Base64.getEncoder().encodeToString(ByteArray(32) { if (it % 4 >= 2) -1 else 0 })}\u001b\\")
        term.print("\u001b_Ga=a,i=7,r=1,z=100,q=2\u001b\\\u001b_Ga=a,i=7,s=3,v=1,q=2\u001b\\")
        val first = images(e, 0, 12).single()[IMAGE_GENERATION]
        val argb = IntArray(8)
        var now = 1_000L
        var next = e.animateImages(now)
        assertTrue("a frame is due", next >= now)
        while (now < 2_000L && e.readImagePixels(7, argb) == first) {
            now = maxOf(next, now + 1)
            next = e.animateImages(now)
        }
        val second = images(e, 0, 12).single()[IMAGE_GENERATION]
        assertNotEquals(first, second)
        assertEquals(second, e.readImagePixels(7, argb))
        assertEquals(0xff0000ff.toInt(), argb[0])
        assertTrue("and the next after it", next > now)
    }

    @Test
    fun anImageInHistoryIsFoundWhereItScrolledTo() {
        val term = TestSession(40, 12, transcriptRows = 500)
        term.print("before\r\n" + place(3, RED_AND_SEE_THROUGH, columns = 4, rows = 2) + "\r\n\r\n")
        term.printLines(0, 30)
        val e = term.emulator
        val before = (-term.history until 0).single { term.text(it, 1).single() == "before" }
        assertTrue(images(e, 0, 12).isEmpty())

        val image = images(e, before - 3, 12).single()
        assertEquals(3L, image[IMAGE_ID])
        assertEquals(before + 1L, image[IMAGE_ROW])
        assertEquals(0L, image[IMAGE_COLUMN])
        assertEquals(40L to 40L, image[IMAGE_WIDTH] to image[IMAGE_HEIGHT])
        assertEquals("over its bottom row only", before + 1L, images(e, before + 2, 5).single()[IMAGE_ROW])
        assertTrue("not over rows above it", images(e, before - 10, 10).isEmpty())
        assertTrue("not over rows below it", images(e, before + 3, 10).isEmpty())
    }

    @Test
    fun anImageTallerThanTheRowsDrawnIsFoundFromItsMiddle() {
        val term = TestSession(40, 12, transcriptRows = 500)
        term.print(place(3, RED_AND_SEE_THROUGH, columns = 4, rows = 30) + "\r\n".repeat(30))
        term.printLines(0, 20)
        val top = images(term.emulator, -term.history, term.history).single()[IMAGE_ROW].toInt()
        val image = images(term.emulator, top + 10, 5).single()
        assertEquals(top.toLong(), image[IMAGE_ROW])
        assertEquals(30L, image[IMAGE_ROWS])
    }

    @Test
    fun anImagePartlyOnTheScreenIsListedOnceAndWhole() {
        val term = TestSession(40, 12, transcriptRows = 500)
        term.print(place(3, RED_AND_SEE_THROUGH, columns = 4, rows = 2) + "\r\n\r\n")
        term.printLines(0, 10)
        // The image's top row is in history now and its bottom row the screen's first.
        assertEquals(1, term.history)
        val image = images(term.emulator, -1, 13).single()
        assertEquals(-1L, image[IMAGE_ROW])
        assertEquals(2L, image[IMAGE_ROWS])
        assertEquals(image[IMAGE_ROW], images(term.emulator, 0, 12).single()[IMAGE_ROW])
    }

    @Test
    fun placeholderCellsShowTheirImageAndNoText() {
        val term = TestSession(40, 12)
        // A virtual placement 2 columns wide, shown where its placeholders are, as Codex's fullscreen view and tmux show one.
        term.print(transmit(42, RED_AND_SEE_THROUGH, "U=1,c=2,r=1"))
        term.print("\u001b[2;5H\u001b[38;5;42m$PLACEHOLDER\u0305\u0305$PLACEHOLDER\u0305\u030d\u001b[39m after")
        val image = images(term.emulator, 0, 12).single()
        assertEquals(42L, image[IMAGE_ID])
        assertEquals(IMAGE_LAYER_BELOW_TEXT.toLong(), image[IMAGE_LAYER])
        assertEquals(4L to 1L, image[IMAGE_COLUMN] to image[IMAGE_ROW])
        assertEquals(2L to 1L, image[IMAGE_COLUMNS] to image[IMAGE_ROWS])
        assertEquals("after", term.text(1, 1).single())
    }

    @Test
    fun imagesAProgramNamesByFileOrSharedMemoryAreNotLoaded() {
        val term = TestSession(40, 12)
        // On the phone, such a name would be the phone's file, not one on the machine the program runs on.
        val file = File.createTempFile("tty-graphics-protocol", ".rgba").apply {
            writeBytes(RED_AND_SEE_THROUGH)
            deleteOnExit()
        }
        val path = Base64.getEncoder().encodeToString(file.absolutePath.toByteArray())
        term.print("\u001b_Ga=T,t=f,f=32,s=4,v=2,i=1,q=2;$path\u001b\\")
        term.print("\u001b_Ga=T,t=t,f=32,s=4,v=2,i=2,q=2;$path\u001b\\")
        val name = Base64.getEncoder().encodeToString("/chompy-test".toByteArray())
        term.print("\u001b_Ga=T,t=s,f=32,s=4,v=2,i=3,q=2;$name\u001b\\")
        for (id in 1..3) assertEquals(0L, term.emulator.getImageSize(id))
        assertTrue(images(term.emulator, 0, 12).isEmpty())
        assertTrue("a temporary file named is left alone", file.exists())
    }

    @Test
    fun aCellKeepsItsSizeThroughResizes() {
        val term = TestSession(40, 12)
        term.session.setRemoteSize(60, 20)
        assertEquals(10 to 20, term.emulator.cellWidthPixels to term.emulator.cellHeightPixels)
        term.print(transmit(5, RED_AND_SEE_THROUGH, "C=1"))
        val image = images(term.emulator, 0, 20).single()
        assertEquals("4 by 2 pixels take a cell", 1L to 1L, image[IMAGE_COLUMNS] to image[IMAGE_ROWS])
        assertEquals(4L to 2L, image[IMAGE_WIDTH] to image[IMAGE_HEIGHT])
    }

    @Test
    fun aSnapshotRestoresItsImagesWithTheServersCells() {
        val snapshot = resource("snapshots/images.snap")
        val direct = TestSession(40, 12, transcriptRows = 1000).apply {
            val vt = resource("snapshots/images.vt")
            session.feed(vt, vt.size)
        }
        val restored = TestSession(40, 12, transcriptRows = 1000)
        SnapshotDecoder().use { decoder ->
            assertEquals(SnapshotDecoder.COMPLETE, decoder.feed(snapshot, 0, snapshot.size))
            assertTrue(restored.session.showSnapshot(decoder))
            assertTrue("the screen's image waits for its pixels, which follow the screen", images(restored.emulator, 0, 12).isEmpty())
            while (restored.session.restoreHistory(decoder, 1) >= 0) Unit
        }
        val e = restored.emulator
        assertEquals("the server's cell", 9 to 18, e.cellWidthPixels to e.cellHeightPixels)
        assertEquals(direct.history, restored.history)
        val latest = images(e, 0, 12).single()
        val directLatest = images(direct.emulator, 0, 12).single()
        assertEquals(2L, latest[IMAGE_ID])
        for (field in listOf(IMAGE_COLUMN, IMAGE_ROW, IMAGE_COLUMNS, IMAGE_ROWS)) assertEquals(directLatest[field], latest[field])
        assertEquals("4 cells of 9 by 2 of 18", 36L to 36L, latest[IMAGE_WIDTH] to latest[IMAGE_HEIGHT])
        val argb = IntArray(8)
        assertEquals(latest[IMAGE_GENERATION], e.readImagePixels(2, argb))
        assertEquals(0x800000ff.toInt(), argb[7])

        val earlier = images(e, -restored.history, restored.history).single()
        val directEarlier = images(direct.emulator, -direct.history, direct.history).single()
        assertEquals(1L, earlier[IMAGE_ID])
        assertEquals(directEarlier[IMAGE_ROW], earlier[IMAGE_ROW])
        e.readImagePixels(1, argb)
        assertEquals(0xffff0000.toInt(), argb[0])
    }

    private companion object {
        const val PLACEHOLDER = "\uDBFB\uDEEE"

        /** 4 by 2 pixels of opaque red, as RGBA, with the last one see-through. */
        val RED_AND_SEE_THROUGH = ByteArray(32) { i ->
            when {
                i % 4 == 0 -> 0xff
                i % 4 == 3 -> if (i == 31) 0 else 0xff
                else -> 0
            }.toByte()
        }
        val RED_AND_SEE_THROUGH_ARGB = IntArray(8) { if (it == 7) 0x00ff0000 else 0xffff0000.toInt() }

        fun transmit(id: Int, rgba: ByteArray, options: String): String =
            "\u001b_Ga=T,f=32,s=4,v=2,i=$id,q=2,$options;${Base64.getEncoder().encodeToString(rgba)}\u001b\\"

        /** An image of 4 by 2 pixels over [columns] by [rows] cells at the cursor, which stays where it is, as Codex places one. */
        fun place(id: Int, rgba: ByteArray, columns: Int, rows: Int) = transmit(id, rgba, "c=$columns,r=$rows,C=1")

        fun images(e: TerminalEmulator, first: Int, count: Int): List<LongArray> {
            var out = LongArray(IMAGE_FIELDS)
            var n = e.readImages(first, count, out)
            if (n < 0) {
                out = LongArray(-n * IMAGE_FIELDS)
                n = e.readImages(first, count, out)
            }
            return (0 until n).map { out.copyOfRange(it * IMAGE_FIELDS, (it + 1) * IMAGE_FIELDS) }
        }

        fun resource(path: String): ByteArray = KittyImagesTest::class.java.classLoader!!.getResource(path)!!.readBytes()
    }
}
