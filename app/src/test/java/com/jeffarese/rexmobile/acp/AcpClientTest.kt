package com.jeffarese.rexmobile.acp

import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class AcpClientTest {
    private val program = AcpProgram("fixture")
    private val directory = """{"type":"directory","agents":[{"id":"sample","name":"Demo"}],"sessions":[],"history":[]}"""

    private class Fake(val available: Boolean = true) : AcpTransport {
        var starts = 0
        val sent = mutableListOf<JsonObject>()
        lateinit var out: AcpOutput
        fun emit(frame: String) = out.accept("\nACP1 ${Json.parseToJsonElement(frame)}\r\n".encodeToByteArray())
        override suspend fun installed(machine: String?) = available && machine == "lab"
        override suspend fun run(
            machine: String?, program: AcpProgram, output: AcpOutput, connected: suspend (AcpWriter) -> Unit,
        ) {
            check(machine == "lab")
            starts++
            out = output
            connected(AcpWriter { sent += Json.parseToJsonElement(it) as JsonObject })
        }
    }

    private suspend fun waitUntil(ok: () -> Boolean) = withTimeout(4_000) {
        while (!ok()) delay(5)
    }

    @Test fun streamUpdatesRowsWithoutRepublishingThePaneOrDraft() = runBlocking {
        val fake = Fake()
        val client = AcpClient(fake, "lab", AcpDrafts())
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.isNotEmpty() }
            fake.emit(directory)
            waitUntil { client.connected }
            client.open(Conversation("live", "sample", "~", live = true))
            fake.emit("""{"type":"hello","session":{"id":"live","agentId":"sample","revision":1,
                "status":"working","items":[{"index":0,"id":"a","type":"assistant","text":"a"}]}}""")
            waitUntil { client.ready }
            client.edit(AcpDraft("in progress"))
            val pane = client.paneSession
            val target = client.target
            for (i in 1..100) {
                fake.emit("""{"type":"session.delta","sessionId":"live","delta":{"revision":${i + 1},
                    "updatedAt":$i,"usage":{"used":$i},"status":"working",
                    "items":[{"index":0,"id":"a","type":"assistant","textOffset":$i,"text":"x"}]}}""")
            }
            waitUntil { client.session?.revision == 101L }
            assertSame(pane, client.paneSession)
            assertSame(target, client.target)
            assertEquals("a" + "x".repeat(100), client.session!!.items.single().string("text"))
            fake.emit("""{"type":"session.delta","sessionId":"live","delta":{"revision":102,"status":"done"}}""")
            waitUntil { client.paneSession?.status == "done" }
            assertSame(client.session, client.paneSession)
            assertEquals(100L, client.paneSession!!.meta.obj("usage")!!.number("used"))
            assertEquals("in progress", client.draft.text)
        } finally { job.cancelAndJoin() }
    }

    @Test fun remoteMirrorsReconnectToTheOwnerWithoutStartingALocalAgent() = runBlocking {
        val fake = Fake()
        val drafts = AcpDrafts()
        val client = AcpClient(fake, "lab", drafts)
        val job = launch { client.run(program) }
        val index = """{"type":"directory","agents":[],"sessions":[
            {"id":"mirror_a","agentId":"codex","machine":"studio","mirrored":true,"cwd":"/work"}]}"""
        try {
            waitUntil { fake.sent.size == 1 }
            fake.emit(index)
            waitUntil { client.connected }
            val chat = client.directory!!.conversations.single()
            assertTrue(chat.live)
            assertEquals("~", chat.localFolder)
            client.open(chat)
            waitUntil { fake.sent.last().string("type") == "open" }
            assertEquals("studio", fake.sent.last().string("machine"))
            assertFalse(fake.sent.last().flag("create"))
            fake.emit("""{"type":"hello","session":{"id":"mirror_a","agentId":"codex","machine":"studio",
                "mirrored":true,"ownerSessionId":"owner","revision":1,"status":"working","items":[]}}""")
            waitUntil { client.ready }
            assertEquals("owner", client.target?.ownerSessionId)
            client.edit(AcpDraft("my follow-up"))
            client.send()
            assertEquals("my follow-up", client.queuedMessages.single().text)
            fake.out.close()
            waitUntil { fake.starts == 2 }
            fake.emit(index)
            waitUntil { fake.sent.count { it.string("type") == "open" } == 2 }
            assertEquals("owner", fake.sent.last().string("ownerSessionId"))
            assertFalse(fake.sent.last().flag("create"))
            fake.emit("""{"type":"gone","sessionId":"mirror_a"}""")
            waitUntil { client.closed }
            client.leave()
            val saved = client.directory!!.conversations.single()
            assertTrue(saved.hasDraft)
            assertEquals("owner", saved.ownerSessionId)
            assertFalse(saved.open(create = true).flag("create"))
            assertTrue(drafts.restore(AcpDirectory("","",JsonObject(emptyMap()),emptyList(),emptyList())).conversations.isEmpty())
            assertFalse(fake.sent.any { it.string("type") == "prompt" })
        } finally { job.cancelAndJoin() }
    }

    @Test fun sameHistoryIdsOnDifferentMachinesAreDistinct() {
        val index = AcpDirectory.from(Json.parseToJsonElement("""{"sessions":[
            {"id":"local","agentId":"codex","acpSessionId":"same","cwd":"/work"}],
            "history":[{"id":"remote","agentId":"codex","acpSessionId":"same","cwd":"/work","machine":"studio"}]}""") as JsonObject)
        val past = index.conversations.last()
        assertEquals(2, index.conversations.size)
        assertFalse(past.live)
        assertEquals("studio", past.open(create = true).string("machine"))
        assertEquals("same", past.open(create = true).string("resumeAcpId"))
    }

    @Test fun missingOrWrongMachineCannotStartClient() = runBlocking {
        for ((fake, machine) in listOf(Fake(false) to "lab", Fake() to null, Fake() to "elsewhere")) {
            val client = AcpClient(fake, machine, AcpDrafts())
            client.run(program)
            assertFalse(client.connected)
            assertNull(client.directory)
            assertNotNull(client.problem)
            assertEquals(0, fake.starts)
        }
    }

    @Test fun reconnectNeverResendsAndOnlyMatchingEchoClearsTheDraft() = runBlocking {
        val fake = Fake()
        val drafts = AcpDrafts()
        val client = AcpClient(fake, "lab", drafts)
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.size == 1 }
            fake.emit(directory)
            waitUntil { client.connected }
            client.open(Conversation.new("sample", "/tmp"))
            val id = client.target!!.id
            val hello = """{"type":"hello","session":{"id":"$id","revision":1,"agentId":"sample","status":"idle","items":[]}}"""
            fake.emit(hello)
            waitUntil { client.ready }
            client.edit(AcpDraft("hello 👋"))
            client.send()
            client.send()
            waitUntil { fake.sent.any { it.string("type") == "prompt" } }
            val prompt = fake.sent.last().string("promptId")
            fake.out.close()
            waitUntil { fake.starts == 2 }
            fake.emit(directory)
            waitUntil { fake.sent.last().string("type") == "open" }
            assertFalse(fake.sent.last().flag("create"))
            assertEquals(id, fake.sent.last().string("sessionId"))
            fake.emit(hello)
            waitUntil { client.ready }
            assertEquals(1, fake.sent.count { it.string("type") == "prompt" })
            assertEquals("hello 👋", client.draft.text)
            fake.emit("""{"type":"session.delta","sessionId":"wrong","delta":{"revision":2,"items":[]}}""")
            fake.emit("""{"type":"session.delta","sessionId":"$id","delta":{"revision":2,"items":[
                {"index":0,"id":"u","type":"user","promptId":"$prompt","text":"hello 👋"}]}}""")
            waitUntil { client.draft.empty }
            assertTrue(drafts[client.target!!].empty)
            client.leave()
            assertNull(client.session)
            assertFalse(client.canSend)
        } finally { job.cancelAndJoin() }
    }

    @Test fun olderBridgeHoldsMessagesAcrossReconnectAndNeverOverwritesNewTyping() = runBlocking {
        val fake = Fake()
        val client = AcpClient(fake, "lab", AcpDrafts())
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.size == 1 }
            fake.emit(directory)
            waitUntil { client.connected }
            client.open(Conversation("live", "sample", "/tmp", live = true))
            val working = """{"type":"hello","session":{"id":"live","revision":1,"agentId":"sample","status":"working","items":[]}}"""
            fake.emit(working)
            waitUntil { client.ready }
            for (text in listOf("first", "skip", "last")) {
                client.edit(AcpDraft(text))
                assertTrue(client.canSend)
                client.send()
            }
            client.removeQueued(client.queuedMessages[1].promptId)
            client.edit(AcpDraft("new typing"))
            assertEquals(listOf("first", "last"), client.queuedMessages.map { it.text })
            assertFalse(fake.sent.any { it.string("type") == "prompt" })
            fake.emit("""{"type":"session.delta","sessionId":"live","delta":{"revision":2,"status":"done"}}""")
            waitUntil { fake.sent.any { it.string("type") == "prompt" } }
            val first = fake.sent.last().string("promptId")
            fake.out.close()
            waitUntil { fake.starts == 2 }
            fake.emit(directory)
            waitUntil { fake.sent.last().string("type") == "open" }
            fake.emit(working)
            waitUntil { client.ready }
            assertTrue(client.queuePaused)
            assertEquals(1, fake.sent.count { it.string("type") == "prompt" })
            fake.emit("""{"type":"session.delta","sessionId":"live","delta":{"revision":2,"status":"done","items":[
                {"index":0,"id":"u","type":"user","promptId":"$first","text":"first"}]}}""")
            waitUntil { fake.sent.last().string("text") == "last" }
            val last = fake.sent.last().string("commandId")
            fake.emit("""{"type":"ack","sessionId":"live","commandId":"$last"}""")
            waitUntil { client.pending == null }
            assertEquals(listOf("first", "last"), fake.sent.filter { it.string("type") == "prompt" }.map { it.string("text") })
            assertEquals("new typing", client.draft.text)
            assertTrue(client.queuedMessages.isEmpty())
        } finally { job.cancelAndJoin() }
    }

    @Test fun aQueuedReceiptOnReconnectConfirmsOnceWithoutSendingAgain() = runBlocking {
        val fake = Fake()
        val client = AcpClient(fake, "lab", AcpDrafts())
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.size == 1 }
            fake.emit(directory)
            waitUntil { client.connected }
            client.open(Conversation("live", "sample", "/tmp", live = true))
            fake.emit("""{"type":"hello","session":{"id":"live","revision":1,"agentId":"sample","status":"working","promptQueue":[],"items":[]}}""")
            waitUntil { client.ready }
            client.edit(AcpDraft("follow up"))
            client.send()
            waitUntil { fake.sent.any { it.string("type") == "prompt" } }
            val id = fake.sent.last().string("promptId")
            fake.out.close()
            waitUntil { fake.starts == 2 }
            fake.emit(directory)
            waitUntil { fake.sent.last().string("type") == "open" }
            fake.emit("""{"type":"hello","session":{"id":"live","revision":2,"agentId":"sample","status":"working",
                "promptQueue":[{"promptId":"$id","text":"follow up","files":[]}],"items":[]}}""")
            waitUntil { client.ready && client.draft.empty }
            assertEquals("follow up", client.queuedMessages.single().text)
            assertEquals(1, fake.sent.count { it.string("type") == "prompt" })
        } finally { job.cancelAndJoin() }
    }

    @Test fun localQueueStaysInItsOwnChatAndStopRequiresResume() = runBlocking {
        val fake = Fake()
        val client = AcpClient(fake, "lab", AcpDrafts())
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.size == 1 }
            fake.emit(directory)
            waitUntil { client.connected }
            val live = Conversation("one", "sample", "/tmp", live = true)
            client.open(live)
            fake.emit("""{"type":"hello","session":{"id":"one","revision":1,"agentId":"sample","status":"working","items":[]}}""")
            waitUntil { client.ready }
            client.edit(AcpDraft(files = listOf(com.jeffarese.rexmobile.rex.UploadFile("image.png", byteArrayOf(1, 2, 3)))))
            client.send()
            client.stop()
            waitUntil { fake.sent.last().string("type") == "cancel" }
            val stop = fake.sent.last().string("commandId")
            fake.emit("""{"type":"session.delta","sessionId":"one","stopReason":"cancelled","delta":{"revision":2,"status":"idle"}}""")
            fake.emit("""{"type":"ack","sessionId":"one","commandId":"$stop"}""")
            waitUntil { client.pending == null && client.queuePaused }
            client.leave()
            client.open(live.copy(id = "two"))
            fake.emit("""{"type":"hello","session":{"id":"two","revision":1,"agentId":"sample","status":"idle","items":[]}}""")
            waitUntil { client.ready }
            assertTrue(client.queuedMessages.isEmpty())
            client.open(live)
            fake.emit("""{"type":"hello","session":{"id":"one","revision":2,"agentId":"sample","status":"idle","items":[]}}""")
            waitUntil { client.ready }
            assertTrue(client.queuePaused)
            assertEquals(listOf("image.png"), client.queuedMessages.single().files)
            assertFalse(fake.sent.any { it.string("type") == "prompt" })
            client.resumeQueue()
            waitUntil { fake.sent.last().string("type") == "prompt" }
            assertEquals("one", fake.sent.last().string("sessionId"))
            assertEquals("AQID", fake.sent.last().rows("files").single().string("data"))
        } finally { job.cancelAndJoin() }
    }

    @Test fun rejectedCommandAndSwitchingChatsPreserveDraft() = runBlocking {
        val fake = Fake()
        val client = AcpClient(fake, "lab", AcpDrafts())
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.isNotEmpty() }
            fake.emit(directory)
            waitUntil { client.connected }
            val chat = Conversation("one", "sample", "/", live = true)
            client.open(chat)
            fake.emit("""{"type":"hello","session":{"id":"one","revision":1,"agentId":"sample","status":"idle","items":[]}}""")
            waitUntil { client.ready }
            client.edit(AcpDraft("unconfirmed"))
            client.send()
            waitUntil { fake.sent.last().string("type") == "prompt" }
            val command = fake.sent.last().string("commandId")
            fake.emit("""{"type":"error","sessionId":"one","commandId":"$command","error":"Not ready"}""")
            waitUntil { client.pending == null }
            assertEquals("Not ready", client.notice)
            assertEquals("unconfirmed", client.draft.text)
            assertNull(client.draft.promptId)
            client.leave()
            client.open(chat.copy(id = "two"))
            assertTrue(client.draft.empty)
            client.leave()
            client.open(chat)
            assertEquals("unconfirmed", client.draft.text)
        } finally { job.cancelAndJoin() }
    }

    @Test fun retiredWarmupRestoresOnceWithoutSendingOrResumingAnEmptySession() = runBlocking {
        val fake = Fake()
        val drafts = AcpDrafts()
        val client = AcpClient(fake, "lab", drafts)
        val job = launch { client.run(program) }
        try {
            waitUntil { fake.sent.isNotEmpty() }
            fake.emit(directory)
            waitUntil { client.connected }
            client.open(Conversation.new("sample", "~/project"))
            client.edit(AcpDraft("Still typing"))
            val id = client.target!!.id
            fake.emit("""{"type":"hello","session":{"id":"$id","revision":1,"agentId":"sample","acpSessionId":"fresh",
                "status":"idle","cwd":"/home/me/project","turnCount":0,"items":[]}}""")
            waitUntil { client.ready }
            client.leave()
            val retired = client.directory!!.conversations.single()
            assertFalse(retired.live)
            assertTrue(retired.hasDraft)
            assertEquals("", retired.acpId)
            assertEquals("/home/me/project", retired.cwd)
            assertTrue(drafts.restore(client.directory!!.copy(agents = emptyList(), conversations = emptyList())).conversations.isEmpty())
            client.open(retired)
            waitUntil { fake.sent.count { it.string("type") == "open" } == 2 }
            assertFalse(fake.sent.last().containsKey("resumeAcpId"))
            assertEquals("Still typing", client.draft.text)
            assertNotEquals(id, client.target!!.id)
            assertTrue(drafts[retired].empty)
            client.open(Conversation.new("sample", "~/elsewhere"), moveDraft = true)
            assertEquals("Still typing", client.draft.text)
            client.leave()
            assertEquals("~/elsewhere", client.directory!!.conversations.single().cwd)
            assertFalse(fake.sent.any { it.string("type") == "prompt" })
        } finally { job.cancelAndJoin() }
    }

    @Test fun switchBackOnlyReusesAnIdleWarmupInTheSameFolder() = runBlocking {
        for (keepWarm in listOf(true, false)) {
            val fake = Fake()
            val client = AcpClient(fake, "lab", AcpDrafts())
            val job = launch { client.run(program) }
            try {
                waitUntil { fake.sent.isNotEmpty() }
                fake.emit("""{"type":"directory","agents":[{"id":"a"},{"id":"b"}],"settings":{"keepWarm":$keepWarm}}""")
                waitUntil { client.connected }
                suspend fun switch(agent: String, path: String, count: Int): String {
                    client.open(Conversation.new(agent, path), moveDraft = true)
                    waitUntil { fake.sent.count { it.string("type") == "open" } == count }
                    val id = client.target!!.id
                    fake.emit("""{"type":"hello","session":{"id":"$id","revision":1,"agentId":"$agent",
                        "status":"idle","cwd":"$path","turnCount":0,"items":[]}}""")
                    waitUntil { client.ready }
                    return id
                }
                val a = switch("a", "/p", 1)
                client.edit(AcpDraft("carry me"))
                val b = switch("b", "/p", 2)
                val back = switch("a", "/p", 3)
                assertEquals(keepWarm, back == a)
                assertEquals(!keepWarm, fake.sent.last().flag("create"))
                assertNotEquals(b, switch("b", "/other", 4))
                assertTrue(fake.sent.last().flag("create"))
                assertEquals("carry me", client.draft.text)
                client.leave()
                assertEquals(1, client.directory!!.conversations.size)
            } finally { job.cancelAndJoin() }
        }
    }

    // Optional end-to-end harness, using Herdr's own mock adapter.
    @Test fun realBridgeOverStdio() = runBlocking {
        val source = System.getenv("HERDR_ACP_ROOT")
        org.junit.Assume.assumeTrue("Set HERDR_ACP_ROOT to run with Herdr’s test agent", !source.isNullOrBlank())
        val script = File("src/test/acp/bridge-fixture.mjs").absoluteFile
        val realProgram = AcpProgram(File("src/main/assets/acp-client.cjs").readText())
        val received = java.util.concurrent.atomic.AtomicLong()
        val transport = object : AcpTransport {
            override suspend fun installed(machine: String?) = true
            override suspend fun run(
                machine: String?, program: AcpProgram, output: AcpOutput, connected: suspend (AcpWriter) -> Unit,
            ) = coroutineScope {
                val home = Files.createTempDirectory("acp-bridge-test-")
                val process = ProcessBuilder(program.argv).apply {
                    environment()["HOME"] = home.toString()
                    environment()["ACP_TEST_HOME"] = home.toString()
                    environment()["NODE_OPTIONS"] = "--import=" + script.toURI().toASCIIString()
                    redirectError(ProcessBuilder.Redirect.INHERIT)
                }.start()
                val reader = launch(Dispatchers.IO) {
                    val bytes = ByteArray(411)
                    while (true) {
                        val count = process.inputStream.read(bytes)
                        if (count < 0) break
                        received.addAndGet(count.toLong())
                        output.accept(bytes, 0, count)
                    }
                    output.close()
                }
                try {
                    connected(AcpWriter {
                        process.outputStream.write(it.encodeToByteArray())
                        process.outputStream.flush()
                    })
                } finally {
                    process.outputStream.close()
                    if (!process.waitFor(4, TimeUnit.SECONDS)) process.destroyForcibly().waitFor()
                    reader.cancel()
                    // The fixture uses a symlink to the read-only mod. Never follow it.
                    Files.walk(home).use { paths ->
                        paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
                    }
                }
            }
        }
        val client = AcpClient(transport, null, AcpDrafts())
        val job = launch { client.run(realProgram) }
        try {
            waitUntil { client.connected }
            assertNull(client.directory!!.agent("claude"))
            assertNull(client.directory!!.agent("codex"))
            client.open(Conversation.new("sample", "~"))
            waitUntil { client.ready }
            assertTrue(client.notice.orEmpty().contains("pinned model is unavailable"))
            client.edit(AcpDraft("HANG"))
            client.send()
            waitUntil { client.session?.busy == true && client.pending == null }
            for (text in listOf("next", "skip", "last")) {
                client.edit(AcpDraft(text))
                assertTrue(client.canSend)
                client.send()
                waitUntil { client.pending == null && client.draft.empty }
            }
            assertEquals(listOf("next", "skip", "last"), client.queuedMessages.map { it.text })
            client.removeQueued(client.queuedMessages[1].promptId)
            waitUntil { client.pending == null && client.queuedMessages.size == 2 }
            val queued = client.target!!
            client.leave()
            client.open(queued)
            waitUntil { client.ready && client.queuedMessages.size == 2 }
            client.stop()
            waitUntil { client.ready && client.queuePaused }
            client.resumeQueue()
            waitUntil { client.session?.items?.lastOrNull()?.string("text") == "Echo: last" && client.session?.status == "done" }
            assertEquals(listOf("HANG", "next", "last"), client.session!!.items.filter { it.string("type") == "user" }.map { it.string("text") })
            assertTrue(client.queuedMessages.isEmpty())
            client.edit(AcpDraft("ASK-CODEX"))
            client.send()
            waitUntil { client.session?.question != null }
            val question = client.session!!.question!!
            assertFalse(client.canSend)
            client.answer(question, buildJsonObject { put("theme", "Dark") })
            waitUntil { client.session?.status == "done" }
            assertTrue(client.session!!.items.any { it.string("type") == "answer" })
            client.edit(AcpDraft("NEED_PERMISSION"))
            client.send()
            waitUntil { client.session?.permission != null }
            val permission = client.session!!.permission!!
            client.permission(permission, permission.rows("options").single { it.string("kind") == "reject_once" })
            waitUntil { client.session?.status == "done" }
            assertEquals("Permission denied by user.", client.session!!.items.last().string("text"))
            val start = received.get()
            client.edit(AcpDraft("TOOL-STREAM"))
            client.send()
            withTimeout(20_000) {
                while (client.session?.items?.lastOrNull()?.string("type") != "tool" ||
                    client.session?.status != "done") delay(10)
            }
            val log = (1..300).joinToString("") { "Line $it".padEnd(159, '.') + "\n" }
            assertEquals(log, client.session!!.items.last().string("output"))
            val bytes = received.get() - start
            println("Mobile ACP tool stream received $bytes bytes including packet framing")
            assertTrue("Unexpected retransmission of tool output: $bytes", bytes < 200_000)
            client.edit(AcpDraft("STREAM"))
            client.send()
            waitUntil { client.session?.items?.lastOrNull()?.string("text")?.length == 40960 }
            waitUntil { client.session?.status == "done" }
            assertTrue(client.draft.empty)
            val before = client.session!!.items
            assertEquals("héllo 🌎".repeat(5120), before.last().string("text"))
            val live = client.target!!
            client.leave()
            client.open(live)
            waitUntil { client.ready }
            assertEquals(before, client.session!!.items)
            client.edit(AcpDraft("MEDIA"))
            client.send()
            waitUntil {
                client.session?.items?.lastOrNull()?.rows("media")?.any { it.string("asset").isNotEmpty() } == true
            }
            val asset = client.session!!.items.last().rows("media").first { it.string("asset").isNotEmpty() }.string("asset")
            val png = client.image(asset)
            assertTrue(png != null && png.take(4).toByteArray().contentEquals(byteArrayOf(-119, 80, 78, 71)))
            assertNull(client.image("../invalid"))
            client.leave()
            client.findHistory("history", "~")
            waitUntil { !client.readingHistory }
            assertEquals(2, client.history!!.size)
            client.open(Conversation.new("config", "~"))
            waitUntil { client.ready }
            assertEquals("model-12", client.session!!.controls.single { it.string("label") == "Model" }.string("currentValue"))
            val plan = client.session!!.controls.single { it.string("type") == "plan" }
            client.change(plan, JsonPrimitive("plan"))
            waitUntil { client.pending == null }
            assertEquals("code", client.session!!.controls.single { it.string("label") == "Mode" }.string("currentValue"))
            assertEquals("plan", client.session!!.controls.single { it.string("type") == "plan" }.string("currentValue"))
            client.leave()
            client.open(Conversation.new("long", "~").copy(acpId = "saved"))
            waitUntil { client.ready }
            assertEquals(1000, client.session!!.items.size)
            client.leave()
            client.open(Conversation.new("steering", "~"))
            waitUntil { client.ready }
            client.edit(AcpDraft("HANG"))
            client.send()
            waitUntil { client.canSteer && client.pending == null }
            client.edit(AcpDraft("separate"))
            client.send(forceQueue = true)
            waitUntil { client.pending == null && client.queuedMessages.size == 1 }
            client.edit(AcpDraft("update"))
            client.send()
            waitUntil { client.session!!.items.any { it.string("text") == "Received update" } }
            assertTrue(client.session!!.items.single { it.flag("steered") }.string("text") == "update")
            assertEquals(1L, client.session!!.meta.number("turnCount"))
            assertEquals("separate", client.queuedMessages.single().text)
            client.edit(AcpDraft("REJECT"))
            client.send()
            waitUntil { client.pending == null && client.notice != null }
            assertEquals("REJECT", client.draft.text)
            assertFalse(client.session!!.items.any { it.string("text") == "REJECT" })
            assertEquals(1, client.queuedMessages.size)
            client.stop()
            waitUntil { client.queuePaused && client.pending == null }
        } finally { job.cancelAndJoin() }
    }
}
