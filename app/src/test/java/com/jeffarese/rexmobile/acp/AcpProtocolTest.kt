package com.jeffarese.rexmobile.acp

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AcpProtocolTest {
    @Test fun onlyNewSessionsRequestAnAppSpace() {
        val chat = Conversation.new("codex", "~/work")
        for (name in listOf("Flock", "Chompy")) {
            assertEquals(name, chat.open(true, name).string("spaceName"))
            assertFalse(chat.open(false, name).containsKey("spaceName"))
            assertFalse(chat.copy(acpId = "saved").open(true, name).containsKey("spaceName"))
        }
    }

    private fun json(raw: String) = Json.parseToJsonElement(raw) as JsonObject
    private val fields = json("""{"id":"s","revision":4,"status":"blocked","pendingPermission":{"requestId":"p"},
        "items":[{"index":0,"type":"user","id":"a","text":"First"},{"index":1,"id":"b","type":"assistant","text":"🌿"}]}""")
    private val session = AcpSession.snapshot(fields, "s")

    @Test fun splitUnicodeFramesAndIgnorePtyNoise() = runBlocking {
        val output = AcpOutput()
        val stream = "echoed input\r\n\u001b[?1049h\nACP1 {\"text\":\"élan 🌿\"}\r\n\nACP1 {\"next\":true}\n"
        for (byte in stream.encodeToByteArray()) output.accept(byteArrayOf(3, byte, 2), 1, 1)
        withTimeout(1_000) {
            assertEquals("élan 🌿", output.read().string("text"))
            assertTrue(output.read().flag("next"))
        }
    }

    @Test fun sparseUpdatesKeepEarlierRowsAndExplicitNullClearsRequests() {
        val next = session.patch(json("""{"sessionId":"s","delta":{"revision":5,"pendingPermission":null,
          "items":[{"index":2,"id":"c","type":"tool"},{"index":1,"type":"assistant","id":"b","textOffset":2,"text":" grows"}]}}"""))
        assertSame(session.items.first(), next.items.first())
        assertEquals("🌿 grows", next.items[1].string("text"))
        assertEquals("🌿", session.items[1].string("text"))
        assertNull(next.permission)
        assertEquals("p", session.permission!!.string("requestId"))
        assertEquals("blocked", next.status)
        assertEquals(3, next.items.size)
    }

    @Test fun compactToolLogsPreserveUnicodeAndFullReplacementsAndRejectGaps() {
        val first = AcpSession.snapshot(json("""{"id":"s","revision":1,"status":"working",
            "items":[{"index":0,"id":"t","type":"tool","output":"🌍"}]}"""), "s")
        fun patch(row: String) = first.patch(json("""{"sessionId":"s","delta":{"revision":2,
            "items":[{"index":0,"id":"t","type":"tool",$row}]}}"""))
        val next = patch(""""outputOffset":2,"output":" next"""")
        assertEquals("🌍 next", next.items.single().string("output"))
        assertFalse("outputOffset" in next.items.single())
        assertEquals("🌍", first.items.single().string("output"))
        assertEquals("reset", patch(""""output":"reset"""").items.single().string("output"))
        assertThrows(IllegalArgumentException::class.java) { patch(""""outputOffset":1,"output":"oops"""") }
        assertThrows(IllegalArgumentException::class.java) { patch(""""outputOffset":2""") }
        assertThrows(IllegalArgumentException::class.java) { patch(""""outputOffset":2,"textOffset":0,"output":"""""") }
    }

    @Test fun sparseUpdatesCrossPageBoundariesAndLeavePriorSnapshotsIntact() {
        fun row(i: Int, text: String) = """{"index":$i,"id":"r$i","type":"assistant","text":"$text"}"""
        val rows = (0 until 1024).joinToString(",") { row(it, "old") }
        val original = AcpSession.snapshot(json("""{"id":"s","revision":1,"items":[$rows]}"""), "s")
        val edits = listOf(1025, 64, 1024, 63, 1023, 0).joinToString(",") { row(it, "new") }
        val next = original.patch(json("""{"sessionId":"s","delta":{"revision":2,"items":[$edits]}}"""))
        assertEquals(1026, next.items.size)
        assertTrue(next.items.indices.filter { next.items[it].string("text") == "new" } == listOf(0, 63, 64, 1023, 1024, 1025))
        assertTrue(original.items.all { it.string("text") == "old" })
        assertSame(original.items[511], next.items[511])
        assertTrue(next.paneChanged)
    }

    @Test fun staleOrIncompleteEventsRequireNewSnapshot() {
        val valid = """{"sessionId":"s","delta":{"revision":5,"items":[{"index":1,"id":"b","type":"assistant","textOffset":2,"text":"x"}]}}"""
        for (event in listOf(
            valid.replace("Offset\":2", "Offset\":1"), valid.replace("index\":1", "index\":4"),
            valid.replace("\"b\"", "\"other\""), valid.replace("\"s\"", "\"elsewhere\""),
            valid.replace("revision\":5", "revision\":7"), valid.replace("revision\":5", "revision\":4"),
        )) {
            assertThrows(IllegalArgumentException::class.java) { session.patch(json(event)) }
        }
        assertThrows(IllegalArgumentException::class.java) { AcpSession.snapshot(fields, "other") }
    }

    @Test fun historyKeepsSeparateFoldersAndNeverTreatsDisconnectedIdsAsLive() {
        val d = AcpDirectory.from(json("""{"sessions":[
          {"id":"live","agentId":"a","cwd":"/one","acpSessionId":"n"},
          {"id":"closed","agentId":"a","cwd":"/two","acpSessionId":"n","disconnected":true}],
          "history":[{"id":"old","agentId":"a","cwd":"/one","acpSessionId":"n"},
          {"id":"past","agentId":"b","cwd":"/one","acpSessionId":"n"}]}"""))
        assertEquals(listOf("live", "past", "closed"), d.conversations.map { it.id })
        assertEquals(listOf(true, false, false), d.conversations.map { it.live })
        assertFalse(d.conversations.first().open(false).containsKey("resumeAcpId"))
    }

    @Test fun planOnlyChangesCollaborationAndKeepsBooleanValuesTyped() {
        val change = controlChange(json("""{"type":"plan","id":"collaboration_mode","choices":[{"value":"plan"}]}"""), JsonPrimitive("plan"))
        assertEquals(json("""{"type":"config","configId":"collaboration_mode","value":"plan"}"""), change)
        val toggle = json("""{"type":"config","id":"fast","choices":[{"value":true}]}""")
        assertTrue(controlChange(toggle, JsonPrimitive(true)).flag("value"))
        assertThrows(IllegalArgumentException::class.java) { controlChange(toggle, JsonPrimitive("true")) }
    }

    @Test fun previewChunksAreOrderedAndBounded() = runBlocking {
        val image = ImageTransfer()
        val first = json("""{"size":5,"offset":0,"data":"AQID"}""")
        val second = json("""{"size":5,"offset":3,"data":"BAU="}""")
        image.receive(first)
        assertFalse(image.result.isCompleted)
        image.receive(second)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), image.result.await())
        for (invalid in listOf(
            first, json("""{"size":5,"offset":4,"data":"BAU="}"""),
            json("""{"size":6,"offset":3,"data":"BAU="}"""),
            json("""{"size":5,"offset":3,"data":"bad!"}"""),
            json("""{"size":5,"offset":3,"data":"BAUG"}"""), json("{}"),
        )) {
            val bad = ImageTransfer()
            bad.receive(first)
            bad.receive(invalid)
            assertTrue(bad.result.isCompleted)
            assertNull(bad.result.await())
        }
        val huge = ImageTransfer()
        huge.receive(json("""{"size":16000000,"offset":0,"data":"AQID"}"""))
        assertTrue(huge.result.isCompleted)
        assertNull(huge.result.await())
    }

    @Test fun directoryHidesOnlyUnpromptedMobileWarmupsWithoutDrafts() {
        val d = AcpDirectory.from(json("""{"agents":[{"id":"a"}],"sessions":[
          {"id":"mobile_warm","agentId":"a","turnCount":0},
          {"id":"desktop","agentId":"a","turnCount":0},
          {"id":"mobile_resumed","agentId":"a","turnCount":0,"resumed":true},
          {"id":"mobile_used","agentId":"a","turnCount":1}]}"""))
        val stash = AcpDrafts()
        assertEquals(listOf("desktop", "mobile_resumed", "mobile_used"), stash.restore(d).conversations.map { it.id })
        stash[d.conversations.first()] = AcpDraft("Unsent")
        val chat = stash.restore(d).conversations.first()
        assertTrue(chat.live && chat.hasDraft)
        assertTrue(stash[chat.copy(agent = "another")].empty)
    }

    /** Optional replay of the actual Herdr stdio test agent captured by the bridge test. */
    @Test fun replayBridgeFixtures() {
        val path = System.getenv("ACP_REPLAY").orEmpty()
        org.junit.Assume.assumeTrue("Set ACP_REPLAY to a captured test stream", path.isNotBlank())
        var live: AcpSession? = null
        var appended = false
        var snapshots = 0
        File(path).forEachLine { frame ->
            val event = json(frame.removePrefix("ACP1 "))
            when (event.string("type")) {
                "hello" -> {
                    val snapshot = event.obj("session")!!
                    val next = AcpSession.snapshot(snapshot, snapshot.string("id"))
                    if (next.id == live?.id) assertEquals(next.items, live!!.items)
                    live = next
                    snapshots++
                }
                "session.delta" -> {
                    live = live!!.patch(event)
                    if (live!!.items.any { it.string("text") == "héllo 🌎".repeat(5120) }) appended = true
                }
            }
        }
        assertTrue(appended)
        assertTrue(snapshots >= 4)
        assertEquals(1000, live!!.items.size)
    }
}
