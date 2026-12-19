package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalPaletteFallbackTest {
    @After
    fun tearDown() {
        RemoteTerminal.syncGlobalFallback(null)
    }

    @Test
    fun syncGlobalFallbackResetsStaleLightSchemeToDefaultColors() {
        val light = RemoteTerminal.DEFAULT_COLORS.copyOf().also {
            it[TextStyle.COLOR_INDEX_FOREGROUND] = 0xff2b2320.toInt()
            it[TextStyle.COLOR_INDEX_BACKGROUND] = 0xfff4ebde.toInt()
        }
        RemoteTerminal.syncGlobalFallback(light)
        val whileLight = TerminalColors().mCurrentColors
        assertEquals(0xff2b2320.toInt(), whileLight[TextStyle.COLOR_INDEX_FOREGROUND])
        assertEquals(0xfff4ebde.toInt(), whileLight[TextStyle.COLOR_INDEX_BACKGROUND])

        RemoteTerminal.syncGlobalFallback(null)
        val afterReset = TerminalColors().mCurrentColors
        assertEquals(RemoteTerminal.DEFAULT_COLORS[TextStyle.COLOR_INDEX_FOREGROUND], afterReset[TextStyle.COLOR_INDEX_FOREGROUND])
        assertEquals(RemoteTerminal.DEFAULT_COLORS[TextStyle.COLOR_INDEX_BACKGROUND], afterReset[TextStyle.COLOR_INDEX_BACKGROUND])
    }

    @Test
    fun parseThemeStartsFromDefaultColorsAndOverridesSuppliedValues() {
        val parsed = RemoteTerminal.parseTheme(
            buildJsonObject {
                put("foreground", "#112233")
                put("background", "#fafafa")
                put("cursor", "#ff0000")
            },
        )
        assertEquals(0xff112233.toInt(), parsed[TextStyle.COLOR_INDEX_FOREGROUND])
        assertEquals(0xfffafafa.toInt(), parsed[TextStyle.COLOR_INDEX_BACKGROUND])
        assertEquals(0xffff0000.toInt(), parsed[TextStyle.COLOR_INDEX_CURSOR])
        assertEquals(RemoteTerminal.DEFAULT_COLORS[1], parsed[1])
    }
}
