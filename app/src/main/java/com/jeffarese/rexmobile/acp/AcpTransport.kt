package com.jeffarese.rexmobile.acp

import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * One transport for each existing authenticated host connection. A machine name
 * always denotes an exact proxy destination. Discovery must never start ACP.
 */
interface AcpTransport {
    suspend fun installed(machine: String?): Boolean

    /** Owns the client process and stream for the lifetime of [connected]. */
    suspend fun run(
        machine: String?,
        program: AcpProgram,
        output: AcpOutput,
        connected: suspend (AcpWriter) -> Unit,
    )
}

fun interface AcpWriter {
    suspend fun write(text: String)
}

class AcpProgram(source: String) {
    // All user input, even paths and adapter IDs, goes over the stream after
    // startup. Only this fixed asset is passed as an argument to Node.
    val argv = listOf(
        "/bin/sh", "-c",
        "$PATH_SETUP exec node -e \"\$1\"",
        "acp-client", source,
    )

    companion object {
        const val PATH_SETUP = "export PATH=\"\$HOME/.local/bin:/opt/homebrew/bin:/usr/local/bin:" +
            "\$HOME/.bun/bin:\$HOME/.cargo/bin:\$HOME/.opencode/bin:\$PATH\";"
    }
}

/** Decode complete UTF-8 frames, never individual PTY fragments. Bound the reader
 * even if a large replay arrives faster than Android can consume it. A lost
 * frame invalidates the stream. The next connection will get a fresh hello. */
class AcpOutput {
    private val frames = Channel<ByteArray>(256)
    private var line = ByteArrayOutputStream()
    private val pending = AtomicInteger()

    @Synchronized
    fun accept(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        var start = offset
        val end = offset + length
        while (start < end) {
            var next = start
            while (next < end && bytes[next] != 10.toByte()) next++
            if (line.size() + next - start > FRAME_LIMIT) return close()
            line.write(bytes, start, next - start)
            if (next == end) return
            val data = line.toByteArray()
            if (line.size() > 128 * 1024) line = ByteArrayOutputStream() else line.reset()
            if (data.size > PREFIX.size && PREFIX.indices.all { data[it] == PREFIX[it] }) {
                if (pending.addAndGet(data.size) > QUEUE_LIMIT || !frames.trySend(data).isSuccess) return close()
            }
            start = next + 1
        }
    }

    fun close() {
        frames.close(IOException("ACP stream ended"))
    }

    suspend fun read(): JsonObject {
        val bytes = frames.receive()
        pending.addAndGet(-bytes.size)
        val text = bytes.decodeToString(PREFIX.size, bytes.size, throwOnInvalidSequence = true)
        return Json.parseToJsonElement(text) as JsonObject
    }

    private companion object {
        val PREFIX = "ACP1 ".encodeToByteArray()
        const val FRAME_LIMIT = 25 * 1024 * 1024
        const val QUEUE_LIMIT = 32 * 1024 * 1024
    }
}
