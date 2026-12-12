package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.view.TestSession
import org.junit.Assert.*
import org.junit.Test

class AgentPickerTest {
    private fun read(text: String) = ScreenReader.read(text.trimIndent().lines(), 0)

    @Test fun codexModelAndWrappedReasoningPages() {
        val models = read("""
            Select Model and Effort

            › 1. GPT-6.3-Astra (current)  Our most capable and
                                          intuitive model.
              2. GPT-6.1 Terra            Efficient model
            ↓
              enter select · esc back
        """).picker!!
        assertEquals(AgentPicker.Page.CODEX, models.page)
        assertTrue(models.below)
        assertEquals("GPT-6.1 Terra", models.rows.last().label)
        assertTrue(models.selected.current)
        val levels = read("""
            Select Reasoning Level for
            GPT-6.3-Astra

              1. Low
            › 2. Medium (default) (current)
              3. More reasoning…

              enter default · s session · esc back
        """).picker!!
        assertEquals("GPT-6.3-Astra", levels.model)
        assertEquals("Medium", levels.selected.label)
        assertTrue(levels.selected.current)
        assertTrue(levels.sessionOnly)
        assertTrue(levels.rows.last().more)
    }

    @Test fun narrowClaudeMenuPreservesScrollAndSessionScope() {
        val menu = read("""
            Select model
            Your pick is the default for new
            sessions.
              ↑ 1 more
              2.  Opus 5.5 ✔        For complex
                                    work
            ❯ 3.  Sonnet 5.5        Most efficient
              ↓ 2 more

            ◉ xHigh effort ←/→ to adjust
            s to use this session only · enter to
            save · esc to cancel
        """).picker!!
        assertEquals(AgentPicker.Page.CLAUDE, menu.page)
        assertTrue(menu.above && menu.below)
        assertEquals("Sonnet 5.5", menu.selected.label)
        assertTrue(menu.rows.first().current)
        assertTrue(menu.sessionOnly)
        assertEquals("xHigh", menu.effort)
    }

    @Test fun neverDriveUnrelatedOrPartialMenus() {
        val header = "Select Model and Effort\n"
        val footer = "\nenter select · esc back"
        for (body in listOf("› 1. One\n  3. Three", "1. One", "❯ 1. One", "› 1. One\n› 2. Two")) {
            assertNull(read(header + body + footer).picker)
        }
        assertNull(read(header + "› 1. One").picker)
        assertNull(read("Allow tool?\n❯ 1. Yes\n2. No" + footer).picker)
    }

    @Test fun placeholderAndSetupCommandsAreNotTurns() {
        val session = TestSession(columns = 52, rows = 12)
        session.print("› /model\r\n› \u001b[2mAsk anything\u001b[0m\r\n  GPT-6.3-Astra medium fast · ~/notes")
        val info = ScreenReader.read(session.emulator)
        assertFalse(info.codexInputBusy)
        assertFalse(info.hasConversation)
        assertEquals("GPT-6.3-Astra", info.footerModel)
        assertEquals("medium", info.codexEffort)
        assertTrue(read("› unsent text").codexInputBusy)
        assertTrue(read("› Plan a trip\n• Done\n›").hasConversation)
    }

    @Test fun claudeDefaultAndUpdatedHeader() {
        val standard = read("""
            Select model
            ❯ 4.  Sonnet 5.5        Most efficient
              ◐ Medium effort (default) ←/→ to adjust
              s to use this session only · enter to save
              · esc to cancel
        """).picker!!
        assertEquals("Medium", standard.effort)
        assertTrue(standard.sessionOnly)
        assertEquals("Sonnet 5.5", read("Sonnet 5.5 with medium effort").footerModel)
    }

    @Test fun geminiScopeAndMore() {
        val screen = """
            │ Select Model                           │
            │ ● 1. Auto                              │
            │   2. Manual                            │
            │ Remember model for future sessions:    │
            │ false (Press Tab to toggle)            │
            │ (Press Esc to close)                   │
            ╰────────────────────────────────────────╯
        """
        val menu = read(screen).picker!!
        assertEquals(AgentPicker.Page.GEMINI, menu.page)
        assertEquals("Auto", menu.selected.label)
        assertTrue(menu.sessionOnly)
        assertTrue(menu.rows.last().more)
        assertFalse(read(screen.replace("false", "true")).picker!!.sessionOnly)
        assertNull(read(screen.replace("false", "unknown")).picker)
    }

    @Test fun openCodeSeparatesFocusFromCurrentAndSkipsProviders() {
        val session = TestSession(columns = 52, rows = 12)
        session.print("    Select model                           esc\r\n    Search\r\n")
        session.print("    \u001b[1mProvider\u001b[0m\r\n  ● First\r\n  \u001b[44;1m  Second   \u001b[0m\r\n")
        session.print("    Connect provider ctrl+a  Favorite ctrl+f")
        val picker = ScreenReader.read(session.emulator).picker!!
        assertEquals(AgentPicker.Page.OPENCODE, picker.page)
        assertEquals(listOf("First", "Second"), picker.rows.map { it.label })
        assertTrue(picker.rows.first().current)
        assertEquals("Second", picker.selected.label)
    }
}
