package com.jeffarese.rexmobile.terminal

import android.graphics.Typeface
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.jeffarese.rexmobile.terminal.view.TestSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A finger sideways drags the whole terminal and two fingers together squeeze it, beside scrolling and zooming. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TerminalViewportSwipeTest {
    private lateinit var activity: ActivityController<ComponentActivity>
    private lateinit var viewport: TerminalViewport
    private lateinit var term: TestSession
    private val drags = mutableListOf<Float>()
    private val ends = mutableListOf<Pair<Float, Boolean>>()
    private var squeezes = 0

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        viewport = TerminalViewport(activity.get(), Typeface.MONOSPACE)
        viewport.onSideDrag = { drags += it }
        viewport.onSideDragEnd = { dx, _, cancelled -> ends += dx to cancelled }
        viewport.onSqueeze = { squeezes++ }
        term = TestSession(40, 10) { viewport.terminalView.onScreenUpdated() }
        viewport.remoteSize = RemoteSize(40, 10)
        activity.get().setContentView(FrameLayout(activity.get()).apply { addView(viewport, FrameLayout.LayoutParams(480, 800)) })
        idle()
        viewport.attach(term.session)
        idle()
        term.printLines(0, 200)
        idle()
    }

    @After
    fun tearDown() = activity.pause().stop().destroy().let { }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private var downTime = 0L
    private var time = 0L

    private fun send(action: Int, vararg at: Pair<Float, Float>) {
        if (action == MotionEvent.ACTION_DOWN) {
            downTime = SystemClock.uptimeMillis()
            time = downTime
        }
        time += 16
        val props = Array(at.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(at.size) { i -> MotionEvent.PointerCoords().apply { x = at[i].first; y = at[i].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(downTime, time, action, at.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        viewport.dispatchTouchEvent(e)
        e.recycle()
    }

    private val secondDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    private val secondUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    /** The middle of the terminal, which is shorter than the viewport. */
    private val middle get() = viewport.terminalView.let { it.top + it.height / 2f }

    /** One finger from [y] in the middle by [dx] and [dy], and up. */
    private fun swipe(dx: Float, dy: Float, y: Float = middle) {
        send(MotionEvent.ACTION_DOWN, 240f to y)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, 240f + dx * i / 10 to y + dy * i / 10)
        send(MotionEvent.ACTION_UP, 240f + dx to y + dy)
        idle()
    }

    private fun pinch(from: Float, to: Float) {
        fun fingers(span: Float) = arrayOf(240f - span / 2 to 300f, 240f + span / 2 to 300f)
        send(MotionEvent.ACTION_DOWN, fingers(from)[0])
        send(secondDown, *fingers(from))
        for (i in 1..12) send(MotionEvent.ACTION_MOVE, *fingers(from + (to - from) * i / 12))
        send(secondUp, *fingers(to))
        send(MotionEvent.ACTION_UP, fingers(to)[0])
        idle()
    }

    @Test
    fun aFingerSidewaysDragsTheTerminal() {
        swipe(-200f, 10f)
        assertTrue("$drags", drags.size > 3 && drags.zipWithNext().all { (a, b) -> b < a })
        assertEquals(1, ends.size)
        assertEquals("let go, not called off", false, ends.single().second)
        assertEquals("a side drag doesn't scroll", 0, viewport.scrollbackRows)
    }

    @Test
    fun soDoesOneInTheEmptySpaceBesideTheTerminal() {
        assertTrue("the terminal leaves room", viewport.terminalView.bottom < 700)
        swipe(-200f, 10f, y = 750f)
        assertTrue("$drags", drags.size > 3)
        assertEquals(listOf(false), ends.map { it.second })
        ends.clear()
        drags.clear()
        swipe(20f, -300f, y = 750f)
        assertEquals(emptyList<Float>(), drags)
    }

    @Test
    fun aFingerDownScrollsEvenWhenItDrifts() {
        swipe(120f, 200f)
        assertEquals(emptyList<Float>(), drags)
        assertEquals(emptyList<Pair<Float, Boolean>>(), ends)
        assertTrue(viewport.scrollbackRows > 0)
    }

    @Test
    fun aSecondFingerCallsTheDragOff() {
        val y = middle
        send(MotionEvent.ACTION_DOWN, 300f to y)
        for (i in 1..5) send(MotionEvent.ACTION_MOVE, 300f - 30f * i to y)
        send(secondDown, 150f to y, 350f to y)
        assertEquals(listOf(true), ends.map { it.second })
        val before = drags.size
        send(MotionEvent.ACTION_MOVE, 120f to y, 380f to y)
        send(secondUp, 120f to y, 380f to y)
        send(MotionEvent.ACTION_UP, 120f to y)
        assertEquals("nothing more of it", before, drags.size)
        assertEquals(1, ends.size)
    }

    @Test
    fun zoomedInAFingerPansInstead() {
        pinch(150f, 400f)
        assertTrue(viewport.terminalView.scaleX > 1f)
        swipe(-200f, 0f)
        assertEquals(emptyList<Float>(), drags)
    }

    @Test
    fun squeezingAsksOnceAndLeavesTheTextAlone() {
        viewport.mode = TerminalViewport.Mode.PHONE
        idle()
        val before = viewport.phoneTextSize
        pinch(400f, 100f)
        assertEquals(1, squeezes)
        assertEquals(before, viewport.phoneTextSize)
    }

    @Test
    fun aSmallPinchStillSetsTheTextSize() {
        viewport.mode = TerminalViewport.Mode.PHONE
        idle()
        val before = viewport.phoneTextSize
        pinch(400f, 300f)
        assertEquals(0, squeezes)
        assertTrue("${viewport.phoneTextSize} < $before", viewport.phoneTextSize < before)
    }
}
