package com.jeffarese.rexmobile.ui

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class LauncherSafetyTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val rex = FakeRex("b1")
    private val model = AppModel(context, rex)
    private val studio = model.hostStore.add("Studio", "studio.test")
    private val laptop = model.hostStore.add("Laptop", "laptop.test")
    private var showStudio by mutableStateOf(true)
    private val opened = CopyOnWriteArrayList<Target>()
    private val requested = CopyOnWriteArrayList<String>()
    private val response = CompletableFuture<JsonElement>()

    @After
    fun tearDown() {
        response.cancel(false)
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    private fun show() {
        rex.handle = { method, payload ->
            if (method == "session.list") {
                // Exercise the new-window path with the app session already open.
                CompletableFuture.completedFuture(buildJsonObject {
                    putJsonArray("sessions") {
                        add(buildJsonObject {
                            put("session_id", "s1")
                            put("label", "Chompy")
                        })
                    }
                })
            } else if (method == "session.new_window") {
                requested += payload.obj("layout")?.obj("block")?.obj("options")?.str("cwd").orEmpty()
                response
            } else rex.answer(method, payload)
        }
        model.settings.lastLaunchMachineKey.value = studio.id
        rule.waitUntil(5_000) { model.connections.value.size == 2 }
        model.connections.value.forEach { it.connect() }
        rule.waitUntil(10_000) {
            model.hostStates.value.size == 2 && model.hostStates.value.all { it.second.status == ConnStatus.ONLINE && it.second.sessions.isNotEmpty() }
        }
        rule.setContent {
            val hosts by model.hostStates.collectAsState()
            RexTheme {
                NewLauncherSheet(
                    model, hosts.filter { showStudio || it.first.id == laptop.id },
                    onLaunched = { opened += it }, onHosts = {}, onDismiss = {},
                )
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("/Users/alex/My Project")
        assertTrue(shows("/Users/alex/My Project"))
    }

    private fun shows(part: String) = rule.onAllNodesWithText(part, substring = true, useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    @Test
    fun changingMachineLeavesPrivatePathsAndCommandsBehind() {
        show()
        rule.onNodeWithText("Custom").performSemanticsAction(SemanticsActions.OnClick)
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("echo example")
        rule.onNodeWithText("Laptop").performSemanticsAction(SemanticsActions.OnClick)
        assertFalse(shows("My Project"))
        assertFalse(shows("echo example"))
        rule.onNodeWithText("Run command").assertIsNotEnabled()
        assertTrue(requested.isEmpty())
    }

    @Test
    fun browsingCannotLaunchThePreviouslySelectedFolder() {
        show()
        rule.onNodeWithText("Browse").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Open Shell").assertDoesNotExist()
        rule.onNodeWithText("Hide browser").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Open Shell").assertExists()
        assertTrue(shows("/Users/alex/My Project"))
        assertTrue(requested.isEmpty())
    }

    @Test
    fun aVanishingMachineCannotRedirectALaunch() {
        show()
        showStudio = false
        rule.waitForIdle()
        rule.onNodeWithText("Open Shell").assertIsNotEnabled()
        assertTrue(requested.isEmpty())
    }

    @Test
    fun startingIsSingleFlightAndPreservesTheExactDirectory() {
        show()
        val open = rule.onNodeWithText("Open Shell")
        open.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(5_000) { requested.isNotEmpty() }
        rule.onNodeWithText("Starting…").assertIsNotEnabled()
        rule.onNodeWithText("Laptop").performSemanticsAction(SemanticsActions.OnClick)
        response.complete(buildJsonObject { put("window_id", "w2") })
        rule.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(studio.id, opened.single().hostId)
        assertEquals("s1", opened.single().sessionId)
        assertEquals("w2", opened.single().windowId)
        assertEquals(listOf("/Users/alex/My Project"), requested.toList())
        assertEquals(studio.id, model.settings.lastLaunchMachineKey.value)
    }
}
