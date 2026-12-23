package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The controls over the message box, and the box rising over the terminal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-mdpi")
class RisingComposerTest {
    @get:Rule val rule = createComposeRule()

    private var rise by mutableFloatStateOf(0f)
    private var box by mutableIntStateOf(52)

    private fun show() = rule.setContent {
        Column(Modifier.fillMaxSize().testTag("screen")) {
            Box(Modifier.weight(1f).fillMaxWidth().testTag("terminal"))
            RisingComposer(rise, bar = {
                // As the keypad's panel does.
                Column(Modifier.height(120.dp).verticalScroll(rememberScrollState())) { Box(Modifier.size(100.dp, 400.dp)) }
                Column(Modifier.verticalScroll(rememberScrollState())) { Box(Modifier.size(100.dp, 40.dp)) }
            }) { Box(Modifier.fillMaxWidth().height(box.dp).testTag("box")) }
        }
    }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun aPanelThatScrollsFitsOverTheBox() {
        show()
        val screen = bounds("screen")
        assertEquals(screen.height - 160.dp - 52.dp, bounds("terminal").height)
        assertEquals(screen.bottom, bounds("box").bottom)
    }

    @Test
    fun aTallBoxRisesOverTheTerminalWithoutResizingIt() {
        show()
        val before = bounds("terminal").height
        rise = 1f
        box = 300
        rule.waitForIdle()
        assertEquals(before, bounds("terminal").height)
        assertEquals(bounds("screen").bottom - 160.dp, bounds("box").bottom)
        assertEquals(300.dp, bounds("box").height)
    }
}
