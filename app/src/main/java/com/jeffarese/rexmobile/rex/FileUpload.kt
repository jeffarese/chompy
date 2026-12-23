package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import com.jeffarese.rexmobile.rex.ssh.reaching
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

const val BYTES_SUBPROTOCOL = "rex.data.bytes.v1"

/** One file of an upload: its name on the terminal's machine and its bytes. */
class UploadFile(val name: String, val bytes: ByteArray)

@Serializable
private data class UploadTicket(val ticket: String)

/** The calls an upload makes on a control connection that is attached to the terminal's session. */
interface UploadCalls : AutoCloseable {
    /** Call a method of the terminal block, named without its creator, such as upload_begin. */
    suspend fun blockMethod(method: String, args: JsonObject): JsonElement
}

/**
 * Uploads files to a terminal's machine, the way a file dropped on a desktop terminal goes: Rex
 * keeps each file in its uploads folder and, once every file of the batch has arrived, types their
 * paths into the terminal as if they were pasted. Claude Code reads an image whose path is pasted.
 *
 * For each file, `com.superlogical.terminal.upload_begin` gives a ticket for a data connection with
 * the `rex.data.bytes.v1` subprotocol. After the HELLO and the server's WELCOME, the file's bytes go
 * in binary messages of at most 64 KiB, then an empty message ends the input. The server closes the
 * connection with 1000 once the file is in place.
 *
 * [connect] opens the control connection a batch is sent over; it stays open until the batch is
 * done, as Rex gives up a stream whose client has left.
 */
class FileUpload(
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val connect: suspend () -> UploadCalls,
) {
    /**
     * Upload [files] as one batch, so their paths are typed together and in order. [onProgress] is
     * told the bytes sent of all of them so far and their total.
     */
    suspend fun upload(files: List<UploadFile>, onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> }) {
        require(files.isNotEmpty())
        val total = files.sumOf { it.bytes.size.toLong() }
        val batch = if (files.size > 1) UUID.randomUUID().toString() else null
        var before = 0L
        connect().use { calls ->
            files.forEachIndexed { index, file ->
                val ticket = RexJson.decodeFromJsonElement<UploadTicket>(calls.blockMethod("upload_begin", buildJsonObject {
                    put("ref", "upload:${UUID.randomUUID()}")
                    put("name", file.name)
                    put("size", file.bytes.size)
                    if (batch != null) {
                        put("batch", batch)
                        put("count", files.size)
                        put("index", index)
                    }
                })).ticket
                val start = before
                send(ticket, file.bytes) { sent -> onProgress(start + sent, total) }
                before += file.bytes.size
            }
        }
        onProgress(total, total)
    }

    /** Send [bytes] on a data connection opened with [ticket], and wait until the server has the file. */
    private suspend fun send(ticket: String, bytes: ByteArray, onSent: (Long) -> Unit) {
        val hello = DataHandshake.hello(ticket)
        val welcomed = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        // Read on OkHttp's thread: the server closing before the input ended is a failure.
        val ended = AtomicBoolean(false)
        val request = Request.Builder()
            .url("${ControlConnection.toWs(baseUrl)}/api/data")
            .header("Sec-WebSocket-Protocol", BYTES_SUBPROTOCOL)
            .build()
        val socket = http.reaching(baseUrl).newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(hello.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (welcomed.isCompleted) return
                when (val reply = DataHandshake.decode(bytes.toByteArray())) {
                    is DataHandshake.Welcome -> welcomed.complete(Unit)
                    is DataHandshake.Reject -> fail(UploadException(DataHandshake.rejectReasons[reply.reason] ?: "rejected (${reply.reason})"))
                    null -> Unit
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                closed(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = closed(code, reason)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                fail(UploadException(t.message ?: "connection lost", t))

            private fun closed(code: Int, reason: String) {
                if (code == 1000 && ended.get()) finished.complete(Unit)
                else fail(UploadException(reason.ifBlank { "closed ($code)" }))
            }

            private fun fail(e: Exception) {
                welcomed.completeExceptionally(e)
                finished.completeExceptionally(e)
            }
        })
        try {
            withTimeout(HANDSHAKE_TIMEOUT_MS) { welcomed.await() }
            var at = 0
            while (at < bytes.size) {
                val n = minOf(FRAME_BYTES, bytes.size - at)
                if (!socket.send(bytes.toByteString(at, n))) throw UploadException("connection lost")
                at += n
                // Keep only a little queued, so progress follows what has actually gone out.
                while (socket.queueSize() > MAX_QUEUED_BYTES && !finished.isCompleted) delay(15)
                if (finished.isCompleted) finished.await()
                onSent(at - socket.queueSize())
            }
            ended.set(true)
            if (!socket.send(ByteString.EMPTY)) throw UploadException("connection lost")
            withTimeout(FINISH_TIMEOUT_MS) { finished.await() }
        } catch (e: Throwable) {
            socket.cancel()
            throw e
        }
    }

    companion object {
        /** The API revision that brought upload_begin. */
        const val UPLOAD_REVISION = 11

        /**
         * Uploads to the terminal [blockId] of [sessionId] on the server at [baseUrl]. Each batch goes
         * over a control connection of its own that speaks [UPLOAD_REVISION], so the app's main
         * connection keeps the revision its messages are read in.
         */
        fun toTerminal(http: OkHttpClient, baseUrl: String, sessionId: String, blockId: String) = FileUpload(http, baseUrl) {
            val welcomed = CompletableDeferred<Unit>()
            val conn = ControlConnection(http, baseUrl, object : ControlListener {
                override fun onWelcome(welcome: Welcome) { welcomed.complete(Unit) }
                override fun onEvent(seq: Long, event: JsonObject) {}
                override fun onClosed(code: Int, reason: String) {
                    welcomed.completeExceptionally(UploadException(reason.ifBlank { "couldn't connect ($code)" }))
                }
            }, reconnectToken = null, apiRevision = UPLOAD_REVISION)
            try {
                withTimeout(HANDSHAKE_TIMEOUT_MS) { welcomed.await() }
                conn.call("session.attach", buildJsonObject { put("session_id", sessionId) })
            } catch (e: Throwable) {
                conn.close()
                throw e
            }
            object : UploadCalls {
                override suspend fun blockMethod(method: String, args: JsonObject) = conn.call(
                    "$TERMINAL_CREATOR.$method",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_id", blockId)
                        put("args", args)
                    },
                )
                override fun close() = conn.close()
            }
        }

        /** The largest binary message a data connection carries. */
        const val FRAME_BYTES = 64 * 1024
        private const val MAX_QUEUED_BYTES = 256L * 1024
        private const val HANDSHAKE_TIMEOUT_MS = 15_000L
        private const val FINISH_TIMEOUT_MS = 60_000L
    }
}

class UploadException(message: String, cause: Throwable? = null) : Exception(message, cause)
