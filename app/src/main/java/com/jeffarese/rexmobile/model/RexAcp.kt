package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.acp.AcpOutput
import com.jeffarese.rexmobile.acp.AcpProgram
import com.jeffarese.rexmobile.acp.AcpTransport
import com.jeffarese.rexmobile.acp.AcpWriter
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.BlockStream
import com.jeffarese.rexmobile.rex.BlockStreamListener
import com.jeffarese.rexmobile.rex.RemoteFiles
import com.jeffarese.rexmobile.rex.SHELL_FLAVOR
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import java.io.IOException

internal class RexAcp(
    private val host: HostConnection,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
) : AcpTransport {
    override suspend fun installed(machine: String?): Boolean {
        if (machine != null) return false
        // Directory metadata only. Never fetch the bridge state or shared settings.
        val sample = host.state.value.blocks.entries.firstOrNull { !it.value.exited } ?: return false
        return RemoteFiles(http, host.config.url, sample.value.sessionId, sample.key).use { files ->
            val home = files.list("").home.takeIf { it.startsWith('/') } ?: return false
            val bin = files.list("$home/.local/bin")
            if (bin.status != "ok") return false
            val names = bin.entries.orEmpty().filter { it.file || it.symlink }.map { it.name }
            "herdr-acp" in names && "herdr-acp-bridge" in names
        }
    }

    override suspend fun run(
        machine: String?,
        program: AcpProgram,
        output: AcpOutput,
        connected: suspend (AcpWriter) -> Unit,
    ) {
        require(machine == null)
        val c = host.ready()
        val known = host.state.value.blocks
        val sid = known.values.first { !it.exited }.sessionId
        val result = c.call("session.new_block", buildJsonObject {
            put("session_id", sid)
            put("flavor", SHELL_FLAVOR)
            put("label", "ACP chat")
            putJsonObject("options") {
                put("command", JsonArray(program.argv.map(::JsonPrimitive)))
                put("interactive", false)
                putJsonObject("exit") { put("on_completion", true) }
            }
        }) as JsonObject
        val bid = requireNotNull(result.str("block_id") ?: (result["block"] as? JsonObject)?.str("block_id"))
        require(bid.isNotBlank() && bid !in known)
        val target = buildJsonObject {
            put("session_id", sid)
            put("block_id", bid)
        }
        val attached = CompletableDeferred<Unit>()
        val stream = BlockStream(http, host.config.url, scope, { host.dataTicket(sid, bid) },
            object : BlockStreamListener {
                override fun onFresh() = Unit
                override fun onReady(streamBytes: Long) {
                    if (!attached.complete(Unit)) output.close()
                }
                override fun onOutput(bytes: ByteArray, offset: Int, length: Int) = output.accept(bytes, offset, length)
                override fun onMessage(msg: JsonObject) = Unit
                override fun onState(state: StreamState, detail: String?) {
                    if (state == StreamState.RECONNECTING || state == StreamState.ENDED || state == StreamState.FAILED) {
                        attached.completeExceptionally(IOException("ACP block disconnected"))
                        output.close()
                    }
                }
            },
        )
        try {
            stream.start()
            withTimeout(15_000) { attached.await() }
            connected(AcpWriter { text ->
                c.call("$TERMINAL_CREATOR.write", buildJsonObject {
                    target.forEach { (key, value) -> put(key, value) }
                    putJsonObject("args") { put("data", text) }
                })
            })
        } finally {
            stream.stop()
            withContext(NonCancellable) {
                runCatching { c.call("block.close", target, timeoutMs = 2_000) }
            }
        }
    }
}
