package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.acp.AcpOutput
import com.jeffarese.rexmobile.acp.AcpProgram
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

class RexAcpTest {
    @Test fun directoryProbeDoesNotRunAnythingAndChatUsesOnlyItsDetachedBlock() = runBlocking {
        val rex = FakeRex("original")
        val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        var installed = false
        rex.handle = { method, payload ->
            calls += method to payload
            when (method) {
                "$TERMINAL_CREATOR.list_dir" -> CompletableFuture.completedFuture(buildJsonObject {
                    val path = payload.obj("args")?.str("path").orEmpty()
                    put("home", "/home/demo")
                    put("path", path)
                    putJsonArray("entries") {
                        if (path == "/home/demo/.local/bin") {
                            add(buildJsonObject { put("name", "herdr-acp"); put("file", true) })
                            if (installed) add(buildJsonObject { put("name", "herdr-acp-bridge"); put("symlink", true) })
                        }
                    }
                })
                "session.new_block" -> CompletableFuture.completedFuture(buildJsonObject { put("block_id", "detached") })
                "$TERMINAL_CREATOR.write" -> {
                    rex.datas.last().output("\nACP1 {\"type\":\"hello\",\"data\":\"🍉\"}\r\n".encodeToByteArray())
                    CompletableFuture.completedFuture(JsonObject(emptyMap()))
                }
                else -> rex.answer(method, payload)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val host = HostConnection(HostConfig(id = "h", label = "Test", url = "https://studio.test"), rex, scope) {}
        try {
            host.connect()
            withTimeout(5_000) { host.state.first { it.status == ConnStatus.ONLINE && it.blocks.isNotEmpty() } }
            assertFalse(host.acp.installed(null))
            installed = true
            assertFalse(host.acp.installed("other"))
            assertTrue(host.acp.installed(null))
            assertTrue(calls.none { it.first in listOf("session.new_block", "$TERMINAL_CREATOR.write", "$TERMINAL_CREATOR.download_begin") })
            val program = AcpProgram("fixture")
            val output = AcpOutput()
            withTimeout(5_000) {
                host.acp.run(null, program, output) { writer ->
                    writer.write("arbitrary draft with quotes ' \"\n")
                    assertEquals("🍉", output.read().str("data"))
                }
            }
            val block = calls.single { it.first == "session.new_block" }.second
            assertEquals("s1", block.str("session_id"))
            assertEquals(program.argv, block.obj("options")!!["command"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(JsonPrimitive(true), block.obj("options")!!.obj("exit")!!["on_completion"])
            assertFalse(block.toString().contains("arbitrary draft"))
            for (method in listOf("data.connect", "$TERMINAL_CREATOR.write", "block.close")) {
                assertEquals("detached", calls.single { it.first == method }.second.str("block_id"))
            }
            assertTrue(calls.none { it.first == "session.new_window" || it.first == "session.create" })
        } finally {
            host.disconnect()
            scope.cancel()
        }
    }
}
