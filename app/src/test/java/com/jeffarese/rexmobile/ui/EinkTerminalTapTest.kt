package com.jeffarese.rexmobile.ui

import android.graphics.Typeface
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.jeffarese.rexmobile.terminal.RemoteSize
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.view.TestSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EinkTerminalTapTest {
    @Test fun wrappedChineseFilenameStaysOnPhoneButOtherTapsReachTheTerminal() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val viewport = TerminalViewport(activity.get(), Typeface.MONOSPACE)
            val view = viewport.terminalView
            val term = TestSession(40, 10) { view.onScreenUpdated() }
            viewport.remoteSize = RemoteSize(40, 10)
            activity.get().setContentView(FrameLayout(activity.get()).apply {
                addView(viewport, FrameLayout.LayoutParams(480, 800))
            })
            shadowOf(Looper.getMainLooper()).idle()
            viewport.attach(term.session)
            shadowOf(Looper.getMainLooper()).idle()
            val name = "對讀版本-1234567890-1234567890-1234567890.html"
            term.print("\u001b[?1049h\u001b[?1000h\u001b[?1006h$name\r\nOK")
            shadowOf(Looper.getMainLooper()).idle()
            term.typed.reset()
            val hits = mutableListOf<MediaTap>()
            val preview = "http://localhost:18790/preview/" + "a".repeat(32)
            val opened = mutableListOf<PreviewTarget>()
            view.installPreviewClicks { col, row, line ->
                val tap = readTap(view.mEmulator, col, row, line)
                tap.intercept(listOf("新稿.html" to preview), null, true, { opened += it }, { hits += tap })
            }
            fun tap(row: Int, mouse: Boolean = false) {
                val time = SystemClock.uptimeMillis()
                val x = view.fontWidth * 1.5f
                val y = view.fontLineSpacingAndAscent + (row + 0.5f) * view.fontLineSpacing
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, time + action * 30, action, x, y, 0)
                    event.source = if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
                    view.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            tap(0)
            tap(1)
            assertEquals(2, hits.size)
            assertTrue(hits.all { it.containsLabel(name) })
            assertEquals(0, term.typed.size())
            term.print("\u001b[4;1H\u001b[4m\u001b[38;2;137;180;250m\u001b]8;;file:///tmp/trial.html\u001b\\先看第三場\u001b[0m")
            shadowOf(Looper.getMainLooper()).idle()
            tap(3)
            tap(3, mouse = true)
            tap(1, mouse = true)
            assertEquals(5, hits.size)
            assertEquals("先看第三場", hits[2].text.trim())
            assertTrue(hits[2].underlined)
            assertEquals(0, term.typed.size())
            term.print("\u001b[5;1H\u001b[4m\u001b]8;;$preview\u001b\\新稿.html\u001b[0m")
            shadowOf(Looper.getMainLooper()).idle()
            tap(4)
            tap(4, mouse = true)
            assertEquals(2, opened.size)
            assertTrue(opened.all { it is PreviewTarget.RemoteUrl && it.resolvedUrl == rewriteLocalPreviewUrl(preview, null) })
            assertEquals(0, term.typed.size())
            tap(2)
            assertTrue(term.typed.toString().contains("\u001b[<0;"))
        } finally {
            activity.pause().stop().destroy()
        }
    }
}
