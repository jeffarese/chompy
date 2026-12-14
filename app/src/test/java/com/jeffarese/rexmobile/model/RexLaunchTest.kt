package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

class RexLaunchTest {
    @Test fun appLaunchCreatesChompyOnceThenReusesItInsteadOfFirstSession() = runBlocking {
        val rex = FakeRex("b1")
        val created = CopyOnWriteArrayList<JsonObject>()
        val windows = CopyOnWriteArrayList<JsonObject>()
        rex.handle = { method, payload ->
            when {
                method == "session.create" -> {
                    created += payload
                    CompletableFuture.completedFuture(buildJsonObject {
                        put("session_id", "mobile")
                        putJsonArray("initial_windows") { add(buildJsonObject {
                            put("window_id", "first")
                            putJsonArray("block_ids") { add(JsonPrimitive("b-new")) }
                        }) }
                    })
                }
                method == "session.list" && created.isNotEmpty() -> CompletableFuture.completedFuture(buildJsonObject {
                    putJsonArray("sessions") {
                        add(buildJsonObject { put("session_id", "s1"); put("label", "Personal") })
                        add(buildJsonObject { put("session_id", "mobile"); put("label", "Chompy") })
                    }
                })
                method == "session.new_window" -> {
                    windows += payload
                    CompletableFuture.completedFuture(buildJsonObject { put("window_id", "second") })
                }
                else -> rex.answer(method, payload)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val host = HostConnection(HostConfig(id = "h1", label = "Mac", url = "https://studio.test"),
            client = rex, scope = scope, onAlert = {})
        try {
            host.connect()
            withTimeout(5_000) { host.state.first { it.status == ConnStatus.ONLINE } }
            val request = LaunchRequest(folder = "/app", kind = LaunchKind.CODEX, spaceName = "Chompy")
            assertEquals("first", host.launchTerminal(request).windowId)
            assertEquals("second", host.launchTerminal(request).windowId)
            assertEquals("Chompy", created.single().str("label"))
            assertEquals("mobile", windows.single().str("session_id"))
        } finally {
            host.disconnect()
            scope.cancel()
        }
    }

    @Test
    fun launchTerminalPassesFolderAndAgentOrBashOptionsToRex() = runBlocking {
        val rex = FakeRex("b1")
        val payloads = CopyOnWriteArrayList<JsonObject>()
        rex.handle = { method, payload ->
            if (method == "session.new_window") {
                payloads += payload
                CompletableFuture.completedFuture(
                    buildJsonObject {
                        put("window_id", "w-new")
                        putJsonArray("block_ids") { add(JsonPrimitive("b-new")) }
                        put("revision", 2)
                    },
                )
            } else {
                rex.answer(method, payload)
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val host = HostConnection(
            config = HostConfig(id = "h1", label = "Studio", url = "https://studio.test"),
            client = rex,
            scope = scope,
            onAlert = {},
        )
        try {
            host.connect()
            withTimeout(5_000) { host.state.first { it.status == ConnStatus.ONLINE } }

            // 1. Launch Claude Code in a specific folder
            val claude = host.launchTerminal(
                LaunchRequest(folder = "~/workspace/app", kind = LaunchKind.CLAUDE),
            )
            assertEquals("s1", claude.sessionId)
            assertEquals("w-new", claude.windowId)
            assertEquals("b-new", claude.blockId)
            val claudeOpts = payloads[0].obj("layout")!!.obj("block")!!.obj("options")!!
            assertEquals("~/workspace/app", claudeOpts.str("cwd"))
            assertEquals(JsonArray(listOf(JsonPrimitive("claude"))), claudeOpts["command"])
            assertEquals(JsonPrimitive(true), claudeOpts["interactive"])

            // 2. Launch Bash in a specific folder
            host.launchTerminal(LaunchRequest(folder = "/tmp", kind = LaunchKind.BASH))
            val bashOpts = payloads[1].obj("layout")!!.obj("block")!!.obj("options")!!
            assertEquals("/tmp", bashOpts.str("cwd"))
            assertEquals("bash", bashOpts.str("shell"))

            // Keep literal spaces and punctuation in an absolute directory from the browser.
            val location = "/Users/alex/Tom's repo 100% "
            host.launchTerminal(LaunchRequest(folder = location))
            val options = payloads[2].obj("layout")!!.obj("block")!!.obj("options")!!
            assertEquals(location, options.str("cwd"))
        } finally {
            host.disconnect()
            scope.cancel()
        }
    }
}
