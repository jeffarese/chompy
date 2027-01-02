package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.jeffarese.rexmobile.model.JoystickSettings
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EinkJoystickTest {
    @get:Rule val rule = createComposeRule()
    private val sent = mutableListOf<Int>()
    private val ready = mutableStateOf(true)
    private val controls = TerminalControls(object : TerminalSink {
        override fun key(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean) { sent += code }
        override fun bytes(bytes: ByteArray) = error("unexpected bytes")
        override fun paste(text: String) = error("unexpected paste")
        override fun choose(prompt: ScreenPrompt, option: PromptOption) = error("unexpected choice")
    }, StickyModifiers())

    private fun show() {
        rule.setContent {
            RexTheme {
                Box(Modifier.swipesVertically({ fail("expanded") }, { fail("collapsed") })) {
                    KeyBar(controls, false, {}, {}, profile = KeyProfile.CODEX,
                        enabled = ready.value, joystick = JoystickSettings())
                }
            }
        }
    }
    private val stick get() = rule.onNodeWithContentDescription("四向搖桿")

    @Test fun flicksAndTapAreDistinct() {
        show()
        for (offset in listOf(Offset(0f,-1f), Offset(0f,1f), Offset(-1f,0f), Offset(1f,0f))) {
            stick.performTouchInput {
                down(center)
                moveBy(offset * height.toFloat())
                up()
            }
        }
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT), sent)
        stick.performTouchInput { click() }
        rule.onNodeWithContentDescription("Right").performClick()
        assertEquals(5, sent.size)
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, sent.last())
    }

    @Test fun stopsOnReleaseAndDisconnect() {
        show()
        rule.mainClock.autoAdvance = false
        stick.performTouchInput { down(center); moveBy(Offset(0f, -height.toFloat())) }
        rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(300)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP), sent)
        rule.mainClock.advanceTimeBy(500)
        assertTrue(sent.size > 1)
        stick.performTouchInput { up() }
        val count = sent.size
        rule.mainClock.advanceTimeBy(500)
        assertEquals(count, sent.size)
        stick.performTouchInput { down(center); moveBy(Offset(height.toFloat(), 0f)) }
        assertEquals("down $sent", count + 1, sent.size)
        rule.runOnUiThread {
            ready.value = false
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(50)
        assertEquals("disconnected $sent", count + 1, sent.size)
        stick.assertIsNotEnabled()
        rule.mainClock.advanceTimeBy(750)
        assertEquals("held $sent", count + 1, sent.size)
        stick.performTouchInput { up() }
        assertEquals(count + 1, sent.size)
    }

    @Test fun slowVerticalFastHorizontalAndReturnToCentre() {
        show()
        rule.mainClock.autoAdvance = false
        for (axis in listOf(Offset(0f, 1f), Offset(1f, 0f))) {
            sent.clear()
            stick.performTouchInput { down(center); moveBy(axis * height.toFloat()) }
            rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
            // Stay between ticks so injecting the next move cannot advance across a repeat.
            rule.mainClock.advanceTimeBy(960)
            val count = sent.size
            if (axis.x == 0f) assertEquals(5, count) else assertEquals(6, count)
            stick.performTouchInput { moveTo(center) }
            assertEquals(count, sent.size)
            rule.mainClock.advanceTimeBy(600)
            stick.performTouchInput { up() }
            assertEquals(count, sent.size)
        }
    }

    @Test fun staysOnAxisAndStopsAtCentre() {
        assertNull(stickDirection(0.2f, 0.7f, null))
        assertEquals("↑", stickDirection(1.1f, -1f, "↑"))
        assertEquals("←", stickDirection(-1f, 1.1f, "←"))
        assertEquals("→", stickDirection(2f, -1f, "↑"))
        assertNull(stickDirection(0.4f, -0.1f, "↑"))
    }

    @Test fun keepsPinsAndHiddenKeysAndCanRestoreOriginal() {
        for (profile in KeyProfile.entries) for (slots in 3..10) {
            val layout = keyLayout(profile, DEFAULT_KEY_BAR_IDS, true, slots, joystick = true)
            assertTrue(KEY_ARROWS in layout.front)
            assertFalse(KEY_ARROWS in layout.extra)
            val hidden = keyLayout(profile, DEFAULT_KEY_BAR_IDS - KEY_ARROWS, true, slots, joystick = true)
            assertFalse(KEY_ARROWS in hidden.front + hidden.extra)
        }
        val pins = listOf("paste", "^R", KEY_ARROWS, "⏎")
        assertEquals(pins.take(2), keyLayout(KeyProfile.CODEX, pins, true, 5, true).front.take(2))
        assertTrue("↑" in keyLayout(KeyProfile.CODEX, DEFAULT_KEY_BAR_IDS, true, 5, false).front)
    }
}
