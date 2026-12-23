package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.PaneId
import com.jeffarese.rexmobile.model.PanePrompts
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TerminalRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pictures of terminals for the tab overview. One already open here is drawn from what it holds; any other is asked
 * of its host once, as text, and drawn off the main thread. Kept only as long as the overview is up.
 */
@Stable
internal class PaneThumbs(context: Context, private val model: AppModel, private val widthPx: Int, private val aspect: Float) {
    private val images = mutableStateMapOf<PaneId, ImageBitmap>()
    private val typeface = RexFonts.terminal(context)
    /** A few at a time, so a host with many tabs isn't asked for all their screens at once. */
    private val turns = Semaphore(3)

    operator fun get(pane: PaneId): ImageBitmap? = images[pane]

    /** The terminal on show, from [topRow] as the user left it, so the overview opens out of exactly what was there. */
    fun drawCurrent(pane: PaneId, topRow: Int) {
        // One just switched to is still empty, which would blank the picture of it that is growing into its place.
        val emulator = model.openTerminal(pane)?.takeIf { !it.syncing.value }?.session?.emulator ?: return
        images[pane] = draw(emulator, topRow, fromTop = true)
    }

    suspend fun load(target: Target) {
        val block = target.blockId ?: return
        val pane = PaneId(target.hostId, block)
        if (pane in images) return
        turns.withPermit {
            if (pane in images) return
            val open = model.openTerminal(pane)?.takeIf { !it.syncing.value }?.session?.emulator
            if (open != null) {
                images[pane] = draw(open, 0, fromTop = false)
                return
            }
            val host = model.connection(target.hostId) ?: return
            val screen = try {
                withTimeoutOrNull(CAPTURE_MS) { model.prompts.capture(host, target.sessionId, block) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The card keeps its icon: a tab is still there to be opened when its screen can't be read.
                null
            } ?: return
            images[pane] = withContext(Dispatchers.Default) { drawCaptured(screen) }
        }
    }

    private fun drawCaptured(screen: PanePrompts.CapturedScreen): ImageBitmap =
        PanePrompts.withScreen(screen.vt, screen.cols, screen.rows) { emulator ->
            val colors = RemoteTerminal.themeColors ?: RemoteTerminal.DEFAULT_COLORS
            colors.copyInto(emulator.mColors.mCurrentColors, endIndex = minOf(colors.size, emulator.mColors.mCurrentColors.size))
            emulator.applyProgramColors()
            draw(emulator, 0, fromTop = false)
        }

    private fun draw(emulator: TerminalEmulator, topRow: Int, fromTop: Boolean): ImageBitmap {
        // One each, as a renderer keeps state while it draws and these run beside each other.
        val renderer = TerminalRenderer(TEXT_PX, typeface)
        val height = (widthPx / aspect).toInt().coerceIn(1, widthPx * 4)
        val columns = emulator.mColumns.coerceIn(1, MAX_COLUMNS)
        // Room at the edges, which the card's round corners would otherwise cut the text at.
        val inset = widthPx * 0.045f
        val scale = (widthPx - 2 * inset) / (columns * renderer.fontWidth)
        val line = renderer.fontLineSpacing * scale
        val skip = if (fromTop) 0 else thumbTopRow(emulator.mRows, lastRow(emulator), ((height - inset) / line).toInt())
        val bitmap = Bitmap.createBitmap(widthPx, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        // The renderer leaves the terminal's background out. The app's own becomes a card's, for a card; any other
        // stays, as the text on it is colored to be read there.
        val own = emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND]
        canvas.drawColor(if (own == Rex.bg.toArgb()) Rex.surface.toArgb() else own)
        canvas.translate(inset, inset - skip * line)
        canvas.scale(scale, scale)
        renderer.render(emulator, canvas, topRow, -1, -1, -1, -1)
        return bitmap.asImageBitmap()
    }

    /** The last row with something on it: its text, or the cursor below that. */
    private fun lastRow(emulator: TerminalEmulator): Int {
        val rows = emulator.screen.getSelectedText(0, 0, emulator.mColumns, emulator.mRows - 1, false, false).trimEnd().count { it == '\n' }
        return maxOf(rows, emulator.cursorRow).coerceIn(0, emulator.mRows - 1)
    }

    private companion object {
        /** A desktop's wide terminal shows its first columns, large enough to tell what it is. */
        const val MAX_COLUMNS = 64
        const val TEXT_PX = 16
        const val CAPTURE_MS = 4_000L
    }
}

/** The first row a picture [fits] rows tall shows, so that it ends with the last row in use, where an agent's question or prompt is. */
internal fun thumbTopRow(rows: Int, lastRow: Int, fits: Int): Int = (lastRow + 1 - fits).coerceIn(0, (rows - 1).coerceAtLeast(0))
