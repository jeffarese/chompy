package com.jeffarese.rexmobile.ui.acp

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.LaunchMachine
import com.jeffarese.rexmobile.model.Settings
import com.jeffarese.rexmobile.rex.UploadFile
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.model.Themes
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.RexTheme
import com.jeffarese.rexmobile.ui.paletteOf
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w392dp-h832dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AcpUiTest {
    @get:Rule val rule = createComposeRule()
    private val writes = CopyOnWriteArrayList<JsonObject>()
    private lateinit var listener: AcpOutput
    private lateinit var root: android.view.View
    private val transport = object : AcpTransport {
        override suspend fun installed(machine: String?) = true
        override suspend fun run(
            machine: String?, program: AcpProgram, output: AcpOutput, connected: suspend (AcpWriter) -> Unit,
        ) {
            listener = output
            connected(AcpWriter { text -> writes += Json.parseToJsonElement(text).jsonObject })
        }
    }
    private val client = AcpClient(transport, null, AcpDrafts())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val style = ChatStyle().apply { set("motion", "reduced") }

    private var keyboard by mutableStateOf(0.dp)
    private val previousPalette = Rex.palette

    @After fun close() { scope.cancel(); Rex.wear(previousPalette) }

    private fun waitFor(condition: () -> Boolean) {
        rule.waitUntil(5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            condition()
        }
    }

    private fun emit(data: String) {
        listener.accept(("\nACP1 " + Json.parseToJsonElement(data) + "\r\n").encodeToByteArray())
    }

    private fun render(items: String = "", extra: String = "", start: Boolean = true, directoryOnly: Boolean = false) {
        scope.launch { client.run(AcpProgram("fixture")) }
        waitFor { writes.isNotEmpty() }
        emit("""{"type":"directory","home":"/home/demo","agents":[
            {"id":"claude","name":"Claude"},{"id":"codex","name":"Codex"},{"id":"gemini","name":"Gemini"}],
            "sessions":[
            {"id":"a","agentId":"codex","title":"Choose the new navigation","status":"blocked","activity":"Needs your input","cwd":"/home/demo/Orbit"},
            {"id":"b","agentId":"claude","title":"Review the settings screen","status":"working","activity":"Read src/settings.ts","cwd":"/home/demo/Orbit"},
            {"id":"c","agentId":"gemini","title":"Check the release notes","status":"done","cwd":"/home/demo/Atlas"}],
            "history":[{"id":"d","agentId":"claude","title":"Simplify the status icons","acpSessionId":"p1","cwd":"/home/demo/Atlas"}]}""")
        waitFor { client.connected }
        if (!directoryOnly) {
            rule.runOnUiThread { client.open(Conversation("chat", "codex", "/home/demo/Orbit", live = true)) }
            if (start) {
                hello(items, extra)
                waitFor { client.ready }
            }
        }
        rule.setContent {
            root = LocalView.current
            RexTheme {
                CompositionLocalProvider(LocalChatStyle provides style) {
                    var settings by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxSize().background(Rex.bg).systemBarsPadding().padding(bottom = keyboard)) {
                        val target = client.target
                        if (target != null) ChatPane(client, target, null, {}, {}, {}, { settings = true })
                        else ChatDirectory(client.directory!!, client, {}, {})
                        if (settings) ChatSettings { settings = false }
                    }
                }
            }
        }
    }

    private fun hello(items: String = "", extra: String = "") {
        emit("""{"type":"hello","session":{"id":"chat","revision":1,"agentId":"codex","cwd":"/home/demo/Orbit",
          "status":"idle","controls":[{"label":"Model","id":"model","type":"config","currentValue":"gpt-6",
            "choices":[{"name":"GPT-6","value":"gpt-6"},{"name":"GPT-6 Mini","value":"mini"}]},
          {"label":"Mode","type":"mode","currentValue":"workspace","choices":[{"name":"Workspace","value":"workspace"}]},
          {"label":"Plan","type":"plan","id":"collaboration_mode","currentValue":"default",
            "choices":[{"value":"default","name":"Default"},{"value":"plan","name":"Plan"}]}],
          "availableCommands":[{"name":"review","description":"Review recent changes"}],
          "items":[$items]$extra}}""")
    }

    private fun snapshot() = rule.runOnIdle {
        Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also {
            root.draw(android.graphics.Canvas(it))
        }
    }

    private fun capture(name: String) {
        val folder = System.getenv("ACP_SCREENS")?.let(::File) ?: return
        folder.mkdirs()
        val bitmap = snapshot()
        File(folder, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }

    @Test fun acpLauncherPreferenceDefaultsOffAndPersistsChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("acp-launch", Context.MODE_PRIVATE)
        val first = Settings(context, prefs)
        assertFalse(first.launchWithAcp.value)
        first.launchWithAcp.value = true
        val second = Settings(context, prefs)
        assertTrue(second.launchWithAcp.value)
        second.launchWithAcp.value = false
        assertFalse(Settings(context, prefs).launchWithAcp.value)
    }

    @Test fun homeShowsOnlyTheInstalledMachineAndRefreshRemovesIt() {
        val checked = mutableListOf<String?>()
        var supported: String? = "lab"
        var selected: LaunchMachine? = null
        val probe = object : AcpTransport by transport {
            override suspend fun installed(machine: String?): Boolean {
                checked += machine
                return machine == supported
            }
        }
        val local = LaunchMachine("h", "Home", null, "Home")
        val lab = local.copy(remoteMachine = "lab", displayName = "Lab")
        val offline = local.copy(remoteMachine = "offline", displayName = "Offline", online = false)
        val machines = listOf(local, lab, offline, LaunchMachine("other", "Other", null, "Other"))
        var refreshing by mutableStateOf(false)
        rule.setContent {
            RexTheme {
                val available = rememberInstalledAcpMachines(machines, refreshing) {
                    if (it.hostId == "h") probe to true else null
                }
                AcpHomeEntry(available) { selected = it }
            }
        }
        rule.onNodeWithContentDescription("ACP chats").assertIsDisplayed().performClick()
        assertEquals(lab, selected)
        assertEquals(listOf(null, "lab"), checked)
        supported = "none"
        rule.runOnIdle { refreshing = true }
        rule.runOnIdle { refreshing = false }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("ACP chats").assertDoesNotExist()
        assertEquals(4, checked.size)
        assertTrue(writes.isEmpty())
    }

    @Test fun welcomeComposerFollowsTheKeyboardAcrossTheCompactBreakpoint() {
        render()
        val editor = rule.onNodeWithContentDescription("Message")
        editor.performTextInput("Keep this draft")
        val bottom = editor.getUnclippedBoundsInRoot().bottom
        for (inset in listOf(250.dp, 320.dp, 390.dp, 0.dp)) {
            rule.runOnIdle { keyboard = inset }
            editor.assertIsDisplayed().assertIsFocused().assertTextContains("Keep this draft")
            assertEquals((bottom - inset).value, editor.getUnclippedBoundsInRoot().bottom.value, 1f)
            rule.onNodeWithContentDescription("Send message").assertIsDisplayed()
        }
    }

    @Test fun userBubbleHasAWholeMessageCopyButton() {
        render("""{"id":"u","type":"user","index":0,"text":"Copy *literal* text."}""")
        rule.onNodeWithContentDescription("Copy your message").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Copied").assertExists()
    }

    @Test fun welcomeKeepsTheDraftWhenTheAgentConnects() {
        render(start = false)
        val editor = rule.onNodeWithContentDescription("Message")
        editor.performTextInput("Review this project")
        assertFalse(client.canSend)
        hello()
        waitFor { client.ready }
        assertEquals("Review this project", client.draft.text)
        rule.onNodeWithContentDescription("Send message").performClick()
        waitFor { writes.last().string("type") == "prompt" }
        assertEquals("Review this project", writes.last().string("text"))
        assertEquals(1, writes.count { it.string("type") == "prompt" })
    }

    @Test fun astraEffortSendsTheProviderValueAndKeepsTheDraft() {
        render()
        rule.onNodeWithContentDescription("Message").performTextInput("Keep my draft")
        val levels = listOf("low", "medium", "high", "xhigh", "max", "ultra", "persistent")
        val choices = levels.joinToString { """{"name":"$it","value":"$it"}""" }
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":2,"controls":[
            {"label":"Model","id":"model","type":"config","currentValue":"gpt-6.3-astra",
             "choices":[{"name":"GPT-6.3 Astra","value":"gpt-6.3-astra"}]},
            {"label":"Effort","id":"reasoning_effort","type":"config","currentValue":"high","choices":[$choices]}]}}""")
        waitFor { client.session?.revision == 2L }
        rule.onNodeWithContentDescription("Effort, High").assertIsDisplayed().performClick()
        rule.onNodeWithText("Persistent").assertIsDisplayed().performClick()
        waitFor { writes.last().string("type") == "config" }
        assertEquals("reasoning_effort", writes.last().string("configId"))
        assertEquals("persistent", writes.last().string("value"))
        assertEquals("Keep my draft", client.draft.text)
    }

    @Test fun modelPickerAndPlanAreSeparateFromPermissions() {
        render()
        rule.onNodeWithText("What’s next in Orbit?").assertIsDisplayed()
        capture("01-welcome-after")
        rule.onNodeWithText("GPT-6").performClick()
        rule.onNodeWithText("GPT-6 Mini").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNodeWithText("Plan").performClick()
        waitFor { writes.any { it.string("type") == "config" } }
        assertEquals("collaboration_mode", writes.last().string("configId"))
        assertEquals("plan", writes.last().string("value"))
        assertFalse(writes.any { it.string("type") == "mode" })
    }

    @Test fun codexQuestionKeepsTheNoteSeparateFromTheDraft() {
        render("""{"id":"u","type":"user","index":0,"text":"Pick a default theme for the app."}""",
            ""","pendingQuestion":{"requestId":"q","fields":[
              {"type":"string","key":"theme","noteKey":"note","other":"Other","title":"Which theme should we use?",
              "description":"Appearance","required":true,"options":[
                {"title":"System (Recommended)","value":"system","description":"Follow the device appearance."},
                {"title":"Dark","value":"dark","description":"Keep the workspace dark at all times."},
                {"title":"Other","value":"Other","description":"Describe your preference below."}]},
              {"type":"string","key":"note","companion":"theme","title":"Note"}]}}""".dropLast(1))
        rule.onNodeWithText("Dark").assertIsDisplayed().performClick()
        capture("03-question-after")
        rule.onNodeWithContentDescription("Type an answer or add a note…").performTextInput("Allow an override")
        rule.onNodeWithText("Send answer").performClick()
        waitFor { writes.last().string("type") == "question" }
        val answer = writes.last().obj("content")!!
        assertEquals("dark", answer.string("theme"))
        assertEquals("Allow an override", answer.string("note"))
        assertTrue(client.draft.empty)
    }

    @Test fun approvalsRequireExplicitSelectionAndDoNotSendPrompts() {
        render("""{"id":"u","type":"user","index":0,"text":"Run the project checks."}""",
            ""","pendingPermission":{"requestId":"approval","toolCall":{"title":"Run the test suite?","rawInput":{"command":"npm test"}},
              "options":[{"optionId":"deny","kind":"reject_once","name":"Deny"},
                {"optionId":"once","kind":"allow_once","name":"Allow once"},
                {"optionId":"always","kind":"allow_always","name":"Always allow"}]}""")
        rule.onAllNodesWithText("Approval needed").onFirst().assertExists()
        capture("04-approval-after")
        rule.onNodeWithText("Always allow").performClick()
        rule.onNodeWithText("Remember this choice?").assertIsDisplayed()
        rule.onNodeWithText("Back").performClick()
        assertFalse(writes.any { it.string("type") == "permission" })
        rule.onNodeWithText("Deny").performClick()
        waitFor { writes.last().string("type") == "permission" }
        assertEquals("deny", writes.last().string("optionId"))
        assertFalse(writes.any { it.string("type") == "prompt" })
    }

    @Test fun followUpsCanBeQueuedRemovedAndResumedWithoutStoppingTheAgent() {
        render("""{"id":"u","type":"user","index":0,"text":"Check app spacing"}""", ""","workingSince":123,"promptQueue":[]""")
        rule.onNodeWithText("Queue").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithContentDescription("Message").performTextInput("Check dark mode")
        rule.onNodeWithContentDescription("Stop turn").assertIsDisplayed()
        rule.onNodeWithText("Queue").assertIsEnabled()
        rule.onNodeWithContentDescription("Queue message").performClick()
        waitFor { writes.last().string("type") == "prompt" }
        val first = writes.last()
        assertTrue(first.flag("queue"))
        val id = first.string("promptId")
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":2,
            "promptQueue":[{"promptId":"$id","text":"Check dark mode","files":[]},{"promptId":"other","text":"Remove me","files":[]}]}}""")
        waitFor { client.pending == null && client.draft.empty }
        rule.onNodeWithText("Check dark mode").assertIsDisplayed()
        rule.onNodeWithContentDescription("Remove queued message 1").performClick()
        waitFor { writes.last().string("type") == "queue" }
        assertEquals(id, writes.last().string("promptId"))
        assertEquals("remove", writes.last().string("action"))
        emit("""{"type":"ack","sessionId":"chat","commandId":"${writes.last().string("commandId")}"}""")
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":3,"workingSince":null,"queuePaused":true,
            "promptQueue":[{"promptId":"other","text":"Another follow-up","files":[]}]}}""")
        waitFor { client.queuePaused }
        rule.onNodeWithText("Resume").performClick()
        waitFor { writes.last().string("action") == "resume" }
        assertEquals("other", writes.last().string("promptId"))
        assertFalse(writes.any { it.string("type") == "cancel" })
    }

    @Test fun followUpsWithAScreenshotKeepTheNextDraftSeparate() {
        render("""{"id":"u","type":"user","index":0,"text":"Check the welcome screen."},
            {"id":"a","type":"assistant","index":1,"text":"I’ll check the layout on both screen sizes."}""",
            ""","workingSince":${System.currentTimeMillis() - 15000},"promptQueue":[]""")
        val file = UploadFile("screen.png", byteArrayOf(1, 2, 3))
        rule.runOnUiThread { client.edit(AcpDraft("Check spacing", listOf(file))) }
        rule.onNodeWithText("screen.png").assertIsDisplayed()
        rule.onNodeWithText("Queue").assertIsEnabled().performClick()
        waitFor { writes.last().string("type") == "prompt" }
        val prompt = writes.last()
        assertTrue(prompt.flag("queue"))
        assertEquals("AQID", prompt.rows("files").single().string("data"))
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":2,
            "promptQueue":[{"promptId":"${prompt.string("promptId")}","text":"Check spacing","files":["screen.png"]}]}}""")
        waitFor { client.pending == null && client.draft.empty }
        rule.onNodeWithContentDescription("Message").performTextInput("Then check dark mode.")
        rule.onNodeWithText("Check spacing · screen.png").assertIsDisplayed()
        rule.onNodeWithText("Queue").assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithContentDescription("Stop turn").assertIsDisplayed()
        capture("09-queue-after")
        assertEquals("Then check dark mode.", client.draft.text)
        assertEquals(1, writes.count { it.string("type") == "prompt" })
    }

    @Test fun streamingUpdatesTheVisibleRowAndExpandingWorkUsesTheLatestOutput() {
        render("""{"id":"t","type":"tool","index":0,"status":"running","verb":"Build","output":"🌍"},
            {"id":"a","type":"assistant","index":1,"text":"First"}""", ""","workingSince":100""")
        val before = client.paneSession
        rule.onNodeWithText("First").assertIsDisplayed()
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":2,
            "items":[{"id":"t","type":"tool","index":0,"status":"running","verb":"Build","outputOffset":2,"output":" next"},
            {"id":"a","type":"assistant","index":1,"textOffset":5,"text":" line"}]}}""")
        waitFor { client.session?.revision == 2L }
        assertSame(before, client.paneSession)
        rule.onNodeWithText("First line").assertIsDisplayed()
        rule.onNodeWithText("🌍 next").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show work").performClick()
        rule.onNodeWithText("Build").performClick()
        rule.onNodeWithText("🌍 next").assertIsDisplayed()
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":3,"items":[
            {"id":"t","type":"tool","index":0,"status":"done","verb":"Build","outputOffset":7,"output":"!"}]}}""")
        waitFor { client.session?.revision == 3L }
        rule.onNodeWithText("🌍 next!").assertIsDisplayed()
        rule.onNodeWithText("Worked").assertIsDisplayed()
    }

    @Test fun transcriptFollowsGrowingTextUntilTheReaderScrollsAway() {
        render("""{"id":"a","type":"assistant","index":0,"text":"First"}""", ""","workingSince":100""")
        val lines = (1..55).joinToString("\n\n") { "Line $it" }
        fun update(revision: Int, text: String) {
            emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":$revision,
                "items":[{"id":"a","type":"assistant","index":0,"text":${JsonPrimitive(text)}}]}}""")
            waitFor { client.session?.revision == revision.toLong() }
            rule.waitForIdle()
        }
        update(2, lines)
        rule.onNodeWithText("Line 55").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }
        rule.onNodeWithText("Latest").assertIsDisplayed()
        update(3, lines + "\n\nLast paragraph")
        rule.onNodeWithText("Last paragraph").assertIsNotDisplayed()
        rule.onNodeWithText("Latest").performClick()
        rule.onNodeWithText("Last paragraph").assertIsDisplayed()
    }

    @Test fun metricTableFitsNarrowScreensWithAlignedUnbrokenHeaders() {
        val table = "| Metric | Previous | Now |\n| --- | ---: | ---: |\n" +
            "| Older message widgets rebuilt in a 500-turn chat | 315–385 | 126–139 |\n" +
            "| Bridge CPU time for streaming tool output | 165 ms | 125 ms |"
        render("""{"id":"a","type":"assistant","index":0,"text":${JsonPrimitive(table)}}""")
        val previous = rule.onNodeWithText("Previous").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val now = rule.onNodeWithText("Now").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(now.height, previous.height, 1f)
        val range = rule.onNodeWithText("315–385").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(previous.right, range.right, 1f)
        assertEquals(previous.height, range.height, 1f)
        rule.onNodeWithText("125 ms").assertIsDisplayed()
    }

    @Test fun transcriptIncludesWorkPlanAndFileEdits() {
        render("""{"id":"u","type":"user","index":0,"text":"Change the default spacing in the app."},
            {"id":"think","type":"thought","index":1,"text":"Checking project files…","endedAt":123},
            {"id":"t","type":"tool","index":2,"title":"Edit","kind":"edit","target":"src/app.js","status":"done","verb":"Edit",
            "diffStats":{"added":2,"removed":1},"diffs":[{"path":"src/app.js","added":2,"removed":1,"lines":[
              {"kind":"ctx","oldLn":1,"newLn":1,"text":"const size = 14;"},
              {"kind":"del","oldLn":2,"text":"const gap = 4;"},
              {"kind":"add","newLn":2,"text":"const gap = 8;"},
              {"kind":"add","newLn":3,"text":"const pad = 12;"}]}]},
            {"id":"a","type":"assistant","index":3,"text":"Updated the spacing in `app.js`. I’ll check the **compact layout** next.","turnMs":1340}""",
            ""","usage":{"used":12000,"size":200000},"plan":{"entries":[{"content":"Update spacing","status":"completed"},
              {"content":"Check compact layout","status":"in_progress"}]}""")
        rule.onNodeWithText("Edit").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show work").performClick()
        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithText("const gap = 8;").assertIsDisplayed()
        rule.onNodeWithContentDescription("Show plan").performClick()
        rule.onNodeWithText("Update spacing").assertIsDisplayed()
        capture("02-edit-after")
        rule.onNodeWithContentDescription("Side by side diff").performClick()
        rule.onNodeWithContentDescription("Inline diff").assertIsDisplayed()
        rule.onNodeWithContentDescription("Quote reply").performClick()
        assertTrue(client.draft.text.startsWith("> Updated"))
    }

    @Test fun localCommandsAndSearchNeverSendAChatMessage() {
        render()
        val editor = rule.onNodeWithContentDescription("Message")
        editor.performTextInput("/style")
        rule.onNodeWithContentDescription("Send message").performClick()
        assertEquals("spine", style.get("chatStyle"))
        editor.performTextInput("/settings")
        rule.onNodeWithContentDescription("Send message").performClick()
        rule.onNodeWithContentDescription("Search settings").performTextInput("braille welcome")
        rule.onNodeWithText("Braille").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Close").performClick()
        assertEquals("braille", style.get("splashStyle"))
        editor.performTextInput("/rev")
        rule.onNodeWithText("Review recent changes").performClick()
        rule.runOnIdle { assertEquals("/review ", client.draft.text) }
        assertFalse(writes.any { it.string("type") == "prompt" })
    }

    @Test fun welcomeIllustrationsLoadAndSwitchWithoutMovingTheDraft() {
        render()
        val editor = rule.onNodeWithContentDescription("Message")
        val bounds = editor.fetchSemanticsNode().boundsInRoot
        val titleTop = rule.onNodeWithText("What’s next in Orbit?").fetchSemanticsNode().boundsInRoot.top.toInt()
        fun artPixels(): Int {
            val bitmap = snapshot()
            val bg = Rex.bg.toArgb()
            val top = titleTop - (108 * root.resources.displayMetrics.density).toInt()
            var count = 0
            for (y in top until titleTop) for (x in 0 until bitmap.width) {
                if (bitmap.getPixel(x, y) != bg) count++
            }
            bitmap.recycle()
            return count
        }
        var first = 0
        for ((key, name) in listOf("braille" to "06-braille-after", "glyphs" to "07-glyphs-after")) {
            rule.runOnIdle { style.set("splashStyle", key) }
            rule.waitUntil(5_000) { artPixels() > 900 }
            assertEquals(bounds, editor.fetchSemanticsNode().boundsInRoot)
            val count = artPixels()
            assertNotEquals(first, count)
            first = count
            capture(name)
        }
    }

    @Config(qualifiers = "en-w320dp-h460dp-xhdpi")
    @Test fun compactMultiSelectSurvivesCollapseAndPageNavigation() {
        render(extra = ""","pendingQuestion":{"requestId":"q","fields":[
          {"type":"array","key":"parts","title":"Navigation","description":"Which views should we keep?",
           "noteKey":"parts_custom","minItems":2,"required":true,"options":[
            {"value":"map","title":"Map","preview":"**Map preview**"},{"value":"list","title":"List"},{"value":"grid","title":"Grid"}]},
          {"type":"string","key":"parts_custom","companion":"parts"},
          {"type":"boolean","key":"offline","required":true,"title":"Support offline use?"}]}""")
        rule.onNodeWithText("Map").performScrollTo().performClick()
        rule.onNodeWithText("Map preview").performScrollTo().assertIsDisplayed()
        capture("08-compact-after")
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Choose at least 2 options.").assertIsDisplayed()
        rule.onNodeWithText("List").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Type an answer or add a note…").performScrollTo().performTextInput("Compact")
        rule.onNodeWithText("Your input").performClick()
        rule.onNodeWithContentDescription("Message").performTextInput("Later")
        rule.onNodeWithText("Your input").performClick()
        rule.onNodeWithText("Next").assertIsDisplayed().performClick()
        rule.onNodeWithText("No").performScrollTo().performClick()
        rule.onNodeWithText("Back").performClick()
        rule.onNodeWithText("List").assertIsSelected()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Send answers").assertIsDisplayed().performClick()
        waitFor { writes.last().string("type") == "question" }
        assertEquals(Json.parseToJsonElement("""{"parts":["map","list"],"parts_custom":"Compact","offline":false}"""),
            writes.last()["content"])
        assertEquals("Later", client.draft.text)
    }

    @Test fun inspectLinksAndBrowseImagesWithoutFetchingExternalPages() {
        val theme = Themes(ApplicationProvider.getApplicationContext()).all.first { it.name == "Chalk" }
        Rex.wear(paletteOf(theme))
        render("""{"id":"u","type":"user","index":0,"text":"Where can I find the design guide?"},
          {"id":"a","type":"assistant","index":1,"text":"## Design guide\nUse the updated **type scale** in the project.\n\n- Open the reference page.\n- Compare both layouts.",
          "media":[{"name":"Typography reference","uri":"https://example.org/guide?section=type"},
            {"name":"List view","uri":"list.png"},{"name":"Grid view","uri":"grid.png"}]}""")
        assertFalse(writes.any { it.string("type") == "image" })
        rule.onNodeWithText("Typography reference").assertIsDisplayed()
        capture("05-light-after")
        rule.onNodeWithText("Typography reference").performClick()
        rule.onNodeWithText("Link destination").assertIsDisplayed()
        rule.onNodeWithText("https://example.org/guide?section=type").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNodeWithText("List view").performClick()
        waitFor { writes.last().string("uri") == "list.png" }
        rule.onNodeWithContentDescription("Next image").performClick()
        waitFor { writes.last().string("uri") == "grid.png" }
        rule.onNodeWithText("2 of 2").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close preview").performClick()
        assertTrue(writes.none { it.string("uri").startsWith("http") })
    }

    @Test fun steeringAndQueueAreSeparateWhileCodexWorks() {
        render("""{"id":"u","type":"user","index":0,"text":"First"}""",
            ""","workingSince":123,"promptQueue":[],"supportsSteering":true""")
        rule.onNodeWithContentDescription("Message").performTextInput("Focus on mobile")
        rule.onNodeWithContentDescription("Stop turn").assertIsDisplayed()
        rule.onNodeWithText("Queue").assertIsDisplayed()
        rule.onNodeWithContentDescription("Send now").performClick()
        waitFor { writes.last().string("type") == "prompt" }
        val first = writes.last()
        assertTrue(first.flag("steer"))
        rule.onNodeWithText("Sent to current turn").assertDoesNotExist()
        emit("""{"type":"session.delta","sessionId":"chat","delta":{"revision":2,
            "items":[{"index":1,"id":"u2","type":"user","promptId":"${first.string("promptId")}","steered":true,"text":"Focus on mobile"}]}}""")
        waitFor { client.draft.empty }
        rule.onNodeWithText("Sent to current turn").assertIsDisplayed()
        rule.onNodeWithContentDescription("Message").performTextInput("Separate task")
        rule.onNodeWithText("Queue").performClick()
        waitFor { writes.last().string("text") == "Separate task" }
        assertFalse(writes.last().flag("steer"))
        assertTrue(writes.last().flag("queue"))
    }

    @Test fun directoryOpensAMirrorByMachineEvenWithoutTheAgentInstalledLocally() {
        render(directoryOnly = true)
        emit("""{"type":"directory","agents":[],"sessions":[
          {"id":"mirror_one","agentId":"codex","machine":"studio","mirrored":true,"title":"Fix the app","cwd":"/work"},
          {"id":"mirror_two","agentId":"codex","machine":"other","mirrored":true,"title":"Other chat","cwd":"/work"}]}""")
        waitFor { client.directory?.conversations?.size == 2 }
        rule.onNodeWithContentDescription("Search chats, machines or folders").performTextInput("studio")
        rule.onNodeWithText("Other chat").assertDoesNotExist()
        rule.onNodeWithText("Live sessions · studio").assertIsDisplayed()
        rule.onNodeWithText("Fix the app").performClick()
        waitFor { writes.last().string("type") == "open" }
        assertFalse(writes.last().flag("create"))
        assertEquals("studio", writes.last().string("machine"))
        assertEquals("mirror_one", writes.last().string("sessionId"))
    }

    @Test fun directoryCanFilterConversationsAndOpenLiveSessions() {
        render(directoryOnly = true)
        rule.onNodeWithText("Live sessions").assertIsDisplayed()
        rule.onNodeWithText("Recent chats").assertIsDisplayed()
        rule.onNodeWithContentDescription("Search chats, machines or folders").performTextInput("Orbit")
        rule.onNodeWithText("Check the release notes").assertDoesNotExist()
        rule.onNodeWithText("Review the settings screen").performClick()
        waitFor { writes.last().string("type") == "open" }
        assertFalse(writes.last().flag("create"))
        assertEquals("b", writes.last().string("sessionId"))
    }
}
