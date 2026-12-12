package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenReader
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AgentSelectorTest {
    @get:Rule val rule = createComposeRule()
    private val sink = PickerRecordingSink()
    private val controls = TerminalControls(sink, StickyModifiers())
    private val screen = mutableStateOf(ScreenInfo())
    private val models = ScreenReader.read(listOf("Select Model and Effort", "› 1. First (current)",
        "  2. Second", "enter select · esc back"), 0)
    private val levels = ScreenReader.read(listOf("Select Reasoning Level for First", "› 1. Low (current)",
        "  2. High", "enter default · s session · esc back"), 0)

    @Test fun effortShortcutWaitsForCurrentAndChecksFocusBeforeApplying() {
        var closed = false
        rule.setContent { RexTheme { AgentSelector(Agent.CODEX, true, screen, controls) { closed = true } } }
        rule.runOnIdle { screen.value = models }
        rule.runOnIdle { assertEquals(listOf(KeyEvent.KEYCODE_ENTER.toString()), sink.sent); screen.value = levels }
        rule.onNodeWithText("High").assertIsEnabled().assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle {
            assertEquals(KeyEvent.KEYCODE_DPAD_DOWN.toString(), sink.sent.last())
            assertFalse(closed)
            screen.value = levels.copy(picker = levels.picker!!.copy(focus = 1))
        }
        rule.runOnIdle {
            assertEquals("s", sink.sent.last())
            assertFalse(closed)
            screen.value = ScreenInfo()
        }
        rule.runOnIdle { assertTrue(closed) }
    }

    @Test fun losingTheMenuDuringNavigationNeverConfirms() {
        screen.value = models
        rule.setContent { RexTheme { AgentSelector(Agent.CODEX, false, screen, controls) {} } }
        rule.onNodeWithText("Second").assertIsEnabled().assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { screen.value = ScreenInfo() }
        rule.runOnIdle { assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN.toString()), sink.sent) }
    }

    @Test fun effortShortcutDoesNotGuessWhenAnotherModelIsHighlighted() {
        screen.value = models.copy(picker = models.picker!!.copy(focus = 1))
        rule.setContent { RexTheme { AgentSelector(Agent.CODEX, true, screen, controls) {} } }
        rule.onNodeWithText("First").assertIsDisplayed()
        rule.runOnIdle { assertTrue(sink.sent.isEmpty()) }
    }

    @Test fun claudeShowsTheWholeSheetWhenTheMenuArrivesDuringOpening() {
        rule.setContent { RexTheme { AgentSelector(Agent.CLAUDE, false, screen, controls) {} } }
        rule.runOnIdle {
            screen.value = ScreenReader.read(listOf("Select model", "❯ 1. Sonnet ✔",
                "2. Opus", "◐ Medium effort (default) ←/→ to adjust",
                "s to use this session only · enter to save · esc to cancel"), 0)
        }
        rule.onNodeWithContentDescription("Raise effort").assertIsDisplayed()
        rule.onNodeWithText("Apply to this session").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertEquals(listOf("s"), sink.sent); screen.value = ScreenInfo() }
    }

    @Test fun afterFirstTurnTheSameActionsAreInMoreKeys() {
        val started = mutableStateOf(false)
        rule.setContent {
            RexTheme {
                KeyBar(controls, false, {}, {}, profile = KeyProfile.CODEX,
                    showActions = !started.value,
                    agentActions = { AgentButtons(Agent.CODEX, null, null, true) { controls.openSettings(Agent.CODEX, it) } })
            }
        }
        rule.onNodeWithText("Model").assertIsDisplayed()
        rule.onNodeWithText("Effort").assertIsDisplayed()
        rule.runOnIdle { started.value = true }
        rule.onNodeWithText("Model").assertDoesNotExist()
        rule.onNodeWithContentDescription("More keys").performClick()
        rule.onNodeWithText("Effort").performClick()
        rule.runOnIdle { assertEquals(listOf("paste /model", KeyEvent.KEYCODE_ENTER.toString()), sink.sent) }
    }
}
