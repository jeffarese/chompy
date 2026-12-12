package com.jeffarese.rexmobile.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.PaneId
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TerminalSheetsTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun searchingIsLocalAndCopyUsesOnlyTheLineOnTheTappedCard() {
        val original = "  TIMEOUT after 50ms"
        var log by mutableStateOf(OutputSnapshot(listOf("Timeout before", "Retry", original, "Info")))
        val copied = mutableListOf<String>()
        rule.setContent {
            RexTheme {
                FindOutputSheet(
                    "Studio", log, onRefresh = { log = OutputSnapshot(listOf("new timeout")) },
                    onCopy = { copied += it }, onDismiss = {},
                )
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("timeout")
        rule.onNodeWithText("2 matching lines", substring = true).assertExists()
        assertTrue(copied.isEmpty())
        rule.onAllNodesWithText("Copy line")[0].performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(original), copied)
        rule.onNodeWithText("Refresh").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("1 matching line", substring = true).assertExists()
        rule.onNodeWithText("new timeout").assertExists()
        rule.onNodeWithText(original).assertDoesNotExist()
        assertEquals(listOf(original), copied)
    }

    @Test
    fun switcherHidesCurrentPaneAndDraftContentsAndOpensTheExactSplit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
        val rex = FakeRex("b1", "b2").apply {
            block("b1").title = "First terminal"
            block("b2").title = "Second terminal"
        }
        val model = AppModel(context, rex)
        try {
            val host = model.hostStore.add("Studio", "studio.test")
            rule.waitUntil(5_000) { model.connection(host.id) != null }
            model.connection(host.id)!!.connect()
            rule.waitUntil(10_000) {
                model.hostStates.value.firstOrNull()?.second?.blocks?.get("b2")?.title == "Second terminal"
            }
            val a = PaneId(host.id, "b1")
            val b = PaneId(host.id, "b2")
            model.drafts[b] = "do not show this"
            model.showPane(b)
            model.showPane(a)
            val opened = mutableListOf<Target>()
            rule.setContent {
                RexTheme { TerminalSwitcher(model, a, "Studio", { opened += it }, {}) }
            }
            rule.onNodeWithText("First terminal").assertDoesNotExist()
            rule.onNodeWithText("do not show this", substring = true).assertDoesNotExist()
            rule.onNodeWithText("Draft").assertExists()
            rule.onNode(hasSetTextAction()).performTextInput("studio second")
            rule.onNodeWithText("Second terminal").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(Target(host.id, "s1", "w1", "b2"), opened.single())
            assertEquals(0, rex.count("block.event"))
        } finally {
            model.connections.value.forEach { it.disconnect() }
            model.scope.cancel()
        }
    }
}
