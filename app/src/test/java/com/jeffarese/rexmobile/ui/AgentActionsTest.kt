package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.terminal.*
import org.junit.Assert.*
import org.junit.Test

internal class PickerRecordingSink : TerminalSink {
    val sent = mutableListOf<String>()
    override fun key(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean) {
        check(!ctrl && !alt)
        sent += if (shift) "shift+$code" else code.toString()
    }
    override fun bytes(bytes: ByteArray) { sent += bytes.decodeToString() }
    override fun paste(text: String) { sent += "paste $text" }
    override fun choose(prompt: ScreenPrompt, option: PromptOption) = error("Unexpected prompt answer")
}

class AgentActionsTest {
    private val sink = PickerRecordingSink()
    private val controls = TerminalControls(sink, StickyModifiers())
    private val enter = KeyEvent.KEYCODE_ENTER.toString()

    @Test fun exactAgentCommandsIgnoreStickyKeys() {
        fun expect(agent: Agent, effort: Boolean, vararg keys: String) {
            controls.modifiers.apply { shift = true; ctrl = true; alt = true }
            sink.sent.clear()
            controls.openSettings(agent, effort)
            assertEquals(agent.title, keys.toList(), sink.sent)
            assertFalse(controls.modifiers.armed)
        }
        for (agent in listOf(Agent.CODEX, Agent.GEMINI, Agent.COPILOT, Agent.HERMES,
                             Agent.ANTIGRAVITY)) {
            expect(agent, false, "paste /model", enter)
        }
        expect(Agent.CODEX, true, "paste /model", enter)
        expect(Agent.CLAUDE, false, "\u001bp")
        expect(Agent.CLAUDE, true, "\u001bp")
        for (agent in listOf(Agent.ANTIGRAVITY, Agent.GROK)) expect(agent, true, "paste /effort", enter)
        expect(Agent.CURSOR, false, "paste /models", enter)
        expect(Agent.PI, false, "\u000c")
        expect(Agent.OMP, false, "\u001bm")
        for (agent in listOf(Agent.PI, Agent.OMP)) expect(agent, true, "shift+${KeyEvent.KEYCODE_TAB}")
        expect(Agent.AMP, false, "\u0013")
        expect(Agent.OPENCODE, false, "\u0018m")
        expect(Agent.OPENCODE, true, "\u0014")
    }

    @Test fun leaveShellsDraftsAndQuestionsAlone() {
        for (name in listOf("zsh", "custom", "codex-wrapper", "", "bash", "node")) assertNull(Agent.from(name))
        assertEquals(Agent.CLAUDE, Agent.from("claude-code"))
        assertEquals(Agent.CODEX, Agent.from("codex-cli"))
        assertTrue(Agent.CLAUDE.canOpen(ScreenInfo(claudeInput = "unfinished")))
        assertFalse(Agent.CODEX.canOpen(ScreenInfo(codexInputBusy = true)))
        for (agent in Agent.entries) {
            assertFalse(agent.canOpen(ScreenInfo(interruptible = true)))
            assertFalse(agent.canOpen(ScreenReader.read(listOf("Continue? [y/N]"), 0)))
        }
    }

    @Test fun onlySingleModelIdsCanReachThePrompt() {
        assertEquals("/model team/test:3.1", modelCommand("team/test:3.1"))
        for (invalid in listOf("", "a\nb", "a\rb", "a b", "a;echo", "--provider", "a\u001b")) {
            assertNull(modelCommand(invalid))
        }
        for (agent in listOf(Agent.GOOSE, Agent.GROK)) controls.openSettings(agent, false)
        assertTrue(sink.sent.isEmpty())
    }

    @Test fun useTheHostTurnCounterEvenWhenStatusIsGone() {
        val fresh = BlockMeta("session")
        val activity = fresh.copy(statuses = listOf(ProgramStatus(state = "blocked", app = "codex")))
        assertFalse(fresh.hasAgentTurn)
        assertTrue(activity.hasAgentTurn)
        assertFalse(activity.copy(turn = 0).hasAgentTurn)
        assertTrue(fresh.copy(turn = 1).hasAgentTurn)
    }

    @Test fun onlyCodexHasLiveEffortKeysAndAnIdleConversationCanStillSwitchModels() {
        val idle = ScreenInfo(hasConversation = true)
        val busy = idle.copy(interruptible = true, codexInputBusy = true)
        for (agent in Agent.entries) {
            assertTrue(agent.controls(idle, ready = true, working = false, blocked = false).canSelect)
            for (access in listOf(agent.controls(busy, true, false, false), agent.controls(idle, true, true, false))) {
                assertFalse(access.canSelect)
                assertEquals("After reply", access.reason)
                assertEquals(agent == Agent.CODEX, access.canStep)
            }
        }
        val typing = Agent.CODEX.controls(idle.copy(codexInputBusy = true), true, false, false)
        assertFalse(typing.canSelect)
        assertTrue(typing.canStep)
    }

    @Test fun questionsMenusAndDisconnectedPanesNeverReceiveEffortShortcuts() {
        val agent = Agent.CODEX
        val info = ScreenInfo(interruptible = true)
        val question = ScreenReader.read(listOf("Continue? [y/N]"), 0)
        val picker = ScreenReader.read(listOf("Select Model and Effort", "› 1. First (current)",
            "  2. Second", "enter select · esc back"), 0)
        assertNotNull(picker.picker)
        val reopen = agent.controls(picker, true, false, false)
        assertTrue(reopen.canSelect)
        assertFalse(reopen.canStep)
        for (access in listOf(agent.controls(info, false, true, false),
            agent.controls(info, true, true, true), agent.controls(question, true, false, false),
            Agent.CLAUDE.controls(picker, true, false, false))) {
            assertFalse(access.canStep)
            assertFalse(access.canSelect)
        }
    }

    @Test fun movementAloneNeverSubmits() {
        controls.modifiers.ctrl = true
        controls.movePicker(-2)
        controls.movePicker(1, horizontal = true)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_RIGHT).map { it.toString() }, sink.sent)
    }
}
