package com.jeffarese.rexmobile.acp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jeffarese.rexmobile.rex.UploadFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.Base64

internal const val ACP_BATCH_LIMIT = 8 * 1024 * 1024
internal const val ACP_FILE_LIMIT = 8
private const val QUEUE_LIMIT = 20

/** Allocate once, and only for a requested, bounded image. Missing or
 * out-of-order bytes invalidate this image without interrupting the chat. */
internal class ImageTransfer {
    val result = CompletableDeferred<ByteArray?>()
    private var bytes: ByteArray? = null
    private var received = 0

    fun receive(event: JsonObject) {
        if (result.isCompleted) return
        try {
            val size = requireNotNull(event.number("size"))
            require(size in 1..15L * 1024 * 1024 && event.number("offset") == received.toLong())
            val payload = event.string("data")
            require(payload.length in 1..180_000)
            val chunk = Base64.getDecoder().decode(payload)
            val target = bytes ?: ByteArray(size.toInt()).also { bytes = it }
            require(size == target.size.toLong() && chunk.isNotEmpty() && received + chunk.size <= target.size)
            chunk.copyInto(target, received)
            received += chunk.size
            if (received == target.size) result.complete(target)
        } catch (_: IllegalArgumentException) {
            result.complete(null)
        }
    }
}

internal data class AcpDraft(
    val text: String = "",
    val files: List<UploadFile> = emptyList(),
    val promptId: String? = null,
) {
    val empty get() = text.isBlank() && files.isEmpty()
}

// Only bridges predating 1.8 need the phone to hold unsent follow-ups.
internal data class AcpOutbox(
    val waiting: List<AcpDraft> = emptyList(),
    val paused: Boolean = false,
    val sending: String? = null,
)

/** Like terminal drafts, these stay in memory, scoped to this connection and
 * machine. A reconnect doesn't imply that a pending prompt was delivered. */
internal class AcpDrafts {
    private data class Entry(val chat: Conversation, val draft: AcpDraft, val outbox: AcpOutbox)
    private val drafts = LinkedHashMap<Triple<String, String, String>, Entry>()
    private val Conversation.key get() = Triple(machine, agent, id)
    operator fun get(chat: Conversation) = drafts[chat.key]?.draft ?: AcpDraft()
    fun outbox(chat: Conversation) = drafts[chat.key]?.outbox ?: AcpOutbox()
    fun canQueue(draft: AcpDraft): Boolean {
        val waiting = drafts.values.flatMap { it.outbox.waiting }
        return waiting.size < QUEUE_LIMIT &&
            (waiting + draft).sumOf { d -> d.files.sumOf { it.bytes.size } } <= 2 * ACP_BATCH_LIMIT
    }

    operator fun set(chat: Conversation, draft: AcpDraft) = save(chat, draft, outbox(chat))

    fun save(chat: Conversation, draft: AcpDraft, outbox: AcpOutbox) {
        drafts.remove(chat.key)
        if (draft.text.isEmpty() && draft.files.isEmpty() && outbox.waiting.isEmpty()) return
        drafts[chat.key] = Entry(chat, draft, outbox)
        while (drafts.size > 24 || drafts.values.sumOf { d -> d.draft.files.sumOf { it.bytes.size } } > 3 * ACP_BATCH_LIMIT) {
            val oldest = drafts.values.firstOrNull { it.outbox.waiting.isEmpty() } ?: break
            drafts.remove(oldest.chat.key)
        }
    }

    // Managed sessions disappear after the last viewer leaves. Never claim a
    // local draft is live or launch a disabled agent to restore it.
    fun restore(index: AcpDirectory): AcpDirectory {
        val unseen = drafts.toMutableMap()
        val listed = index.conversations.mapNotNull { chat ->
            val saved = unseen.remove(chat.key)
            when {
                saved != null -> chat.copy(hasDraft = true, ownerSessionId = saved.chat.ownerSessionId)
                chat.warmup -> null
                else -> chat
            }
        }
        val retired = unseen.values.toList().asReversed().mapNotNull { (chat, draft) ->
            if (chat.machine.isNotEmpty() || index.agent(chat.agent) == null) return@mapNotNull null
            val fresh = chat.warmup && draft.promptId == null
            chat.copy(live = false, hasDraft = true, acpId = if (fresh) "" else chat.acpId)
        }
        return index.copy(conversations = retired + listed)
    }
}

private data class Outgoing(val message: JsonObject, val files: List<UploadFile> = emptyList()) {
    fun encode(): String {
        if (files.isEmpty()) return message.toString()
        val payload = buildJsonArray {
            for (file in files) add(buildJsonObject {
                put("name", file.name)
                put("data", Base64.getEncoder().encodeToString(file.bytes))
            })
        }
        return message.with("files", payload).toString()
    }
}

/**
 * One foreground subscription. All state and commands belong to the caller's
 * UI coroutine. Frame decoding and serializing file batches run off the UI.
 * Each connection has its own outbound queue. Only a read-only reattach can
 * cross the connection boundary, never creation, a prompt, or an approval.
 */
internal class AcpClient(
    private val transport: AcpTransport,
    private val machine: String?,
    private val drafts: AcpDrafts,
    private val spaceName: String? = null,
) {
    var directory by mutableStateOf<AcpDirectory?>(null)
        private set
    private var listing: AcpDirectory? = null
    var target by mutableStateOf<Conversation?>(null)
        private set
    // Visible transcript rows observe the exact revision. The header, draft
    // and controls only need a new snapshot when their inputs change.
    private var latest by mutableStateOf<AcpSession?>(null)
    var paneSession by mutableStateOf<AcpSession?>(null)
        private set
    var session: AcpSession?
        get() = latest
        private set(value) {
            latest = value
            if (value == null || value.paneChanged) paneSession = value
        }
    var connected by mutableStateOf(false)
        private set
    var opening by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var closed by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
    var draft by mutableStateOf(AcpDraft())
        private set
    private var outbox by mutableStateOf(AcpOutbox())
    var pending by mutableStateOf<String?>(null)
        private set
    var history by mutableStateOf<List<Conversation>?>(null)
        private set
    var readingHistory by mutableStateOf(false)
        private set
    private var historyKey: String? = null
    private var outbound: Channel<Outgoing>? = null
    private var commandId: String? = null
    private var commandStarted = 0L
    private var openedAt = 0L
    private var standby: Conversation? = null
    private var standbySince = 0L
    private val images = mutableMapOf<String, ImageTransfer>()
    var fileProgress by mutableFloatStateOf(0f)
        private set
    val ready get() = connected && !opening && !closed && paneSession?.ready == true
    val canSend get() = ready && pending == null && !draft.empty
    val queuedMessages: List<QueuedMessage> get() {
        val remote = paneSession?.queuedMessages.orEmpty()
        if (outbox.waiting.isEmpty()) return remote
        return remote + outbox.waiting.map {
            QueuedMessage(requireNotNull(it.promptId), it.text.take(320), it.files.map { file -> file.name })
        }
    }
    val queuePaused get() = outbox.paused || paneSession?.queuePaused == true

    suspend fun run(program: AcpProgram) {
        var attempt = 0
        problem = null
        while (currentCoroutineContext().isActive) {
            val queue = Channel<Outgoing>(32)
            val output = AcpOutput()
            try {
                if (!withTimeout(10_000) { transport.installed(machine) }) {
                    listing = null
                    directory = null
                    session = null
                    problem = "Herdr ACP isn’t installed on this machine."
                    return
                }
                transport.run(machine, program, output) { writer ->
                    outbound = queue
                    coroutineScope {
                        launch {
                            for (request in queue) {
                                val line = withContext(Dispatchers.Default) { request.encode() + "\n" }
                                // Never split a surrogate pair across two terminal.write calls.
                                var at = 0
                                while (at < line.length) {
                                    var end = minOf(line.length, at + 32768)
                                    if (line[end - 1].isHighSurrogate() && end < line.length) end--
                                    writer.write(line.substring(at, end))
                                    at = end
                                    if (request.files.isNotEmpty() && commandId == request.message.string("commandId")) {
                                        fileProgress = at.toFloat() / line.length
                                        commandStarted = System.nanoTime()
                                    }
                                }
                            }
                        }
                        launch {
                            while (isActive) {
                                delay(15_000)
                                val now = System.nanoTime()
                                if ((commandId != null && now - commandStarted > 90_000_000_000L) ||
                                    (opening && now - openedAt > 100_000_000_000L)) {
                                    throw IOException("ACP response timeout")
                                }
                                enqueue(message("ping"))
                            }
                        }
                        enqueue(message("start"))
                        while (isActive) {
                            val event = withTimeout(42_000) { withContext(Dispatchers.Default) { output.read() } }
                            if (event.string("type") == "unavailable") {
                                problem = event.string("error")
                                listing = null
                                directory = null
                                session = null
                                throw IOException("ACP unavailable")
                            }
                            receive(event)
                            if (connected && !opening) attempt = 0
                        }
                    }
                }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                if (problem != null) return
            } finally {
                queue.cancel()
                output.close()
                outbound = null
                standby = null
                connected = false
                opening = false
                clearCommand()
                clearHistory()
                clearImages()
            }
            if (++attempt > 3) {
                problem = "Lost the ACP connection. Your draft is still here."
                return
            }
            delay(700L * attempt * attempt)
        }
    }

    private fun enqueue(message: JsonObject, files: List<UploadFile> = emptyList()): Boolean =
        outbound?.trySend(Outgoing(message, files))?.isSuccess == true

    private fun message(type: String) = buildJsonObject { put("type", type) }

    fun refresh() {
        if (connected && target == null) enqueue(message("list"))
    }

    fun open(chat: Conversation, moveDraft: Boolean = false) {
        if (!connected || pending != null || (chat.machine.isEmpty() && directory?.agent(chat.agent) == null)) return
        val previous = target
        // A single, still-empty adapter can be reattached on a quick switch
        // back. The bridge owns teardown. Never reuse an active conversation.
        val switching = moveDraft && ready && previous?.warmup == true && previous.agent != chat.agent &&
            previous.cwd == chat.cwd && !chat.live && chat.acpId.isEmpty() && session?.status == "idle" &&
            session?.items?.isEmpty() == true && session?.request == null && directory?.settings?.string("keepWarm") != "false"
        val now = System.nanoTime()
        val warm = standby?.takeIf {
            switching && it.agent == chat.agent && it.cwd == chat.cwd && now - standbySince < 45_000_000_000L
        }
        val next = warm ?: if (chat.live || chat.mirrored) chat else chat.copy(id = "mobile_" + newId())
        if (!enqueue(next.open(create = !next.live, spaceName = spaceName))) return
        standby = if (switching) previous else null
        standbySince = now
        clearImages()
        clearHistory()
        val source = if (moveDraft && previous?.machine == chat.machine && drafts[chat].empty) previous else chat
        draft = drafts[source]
        // A draft may follow the agent picker. A queue belongs to one chat.
        outbox = drafts.outbox(chat)
        if (next.id != chat.id && outbox.waiting.isNotEmpty()) {
            outbox = outbox.copy(paused = true)
            drafts.save(chat, AcpDraft(), AcpOutbox())
        }
        if (next.id != source.id || next.agent != source.agent) {
            drafts[source] = AcpDraft()
            drafts.save(next, draft, outbox)
        }
        target = next
        session = null
        closed = false
        notice = null
        opening = true
        openedAt = System.nanoTime()
    }

    fun leave() {
        if (connected) enqueue(message("detach"))
        standby = null
        clearImages()
        clearCommand()
        closed = false
        opening = false
        target = null
        session = null
        notice = null
        draft = AcpDraft()
        outbox = AcpOutbox()
        directory = listing?.let(drafts::restore)
        refresh()
    }

    fun findHistory(agent: String, folder: String) {
        if (!connected) return
        val key = newId()
        if (!enqueue(buildJsonObject {
            put("type", "history")
            put("key", key)
            put("agent", agent)
            put("cwd", folder)
        })) return
        historyKey = key
        readingHistory = true
        history = null
    }

    fun clearHistory() {
        historyKey = null
        history = null
        readingHistory = false
    }

    fun edit(value: AcpDraft) {
        val chat = target ?: return
        if (pending == "prompt") return
        if (value.text.length > 200_000) {
            notice = "This message is longer than 200,000 characters."
            return
        }
        if (value.files.size > ACP_FILE_LIMIT || value.files.sumOf { it.bytes.size.toLong() } > ACP_BATCH_LIMIT) {
            notice = "Choose up to eight files, 8 MB total."
            return
        }
        saveDraft(chat, value.copy(promptId = null))
    }

    private fun saveDraft(chat: Conversation, value: AcpDraft) {
        draft = value
        drafts.save(chat, value, outbox)
    }

    val canSteer get() = paneSession?.canSteer == true && !draft.text.trimStart().startsWith("/")

    fun send(forceQueue: Boolean = false) {
        if (!canSend) return
        val chat = session ?: return
        standby = null
        val prompt = draft.copy(promptId = newId())
        if (canSteer && !forceQueue) {
            if (sendPrompt(prompt, steer = true)) saveDraft(target!!, prompt)
        } else if (queuedMessages.size >= QUEUE_LIMIT) {
            notice = "Queue full. Remove a message or wait for the next turn."
        } else if ((!chat.supportsQueue && !chat.canPrompt) || outbox.waiting.isNotEmpty()) {
            if (!drafts.canQueue(prompt)) {
                notice = "Local queue full. Wait or remove messages before adding more."
                return
            }
            outbox = outbox.copy(waiting = outbox.waiting + prompt)
            saveDraft(target!!, AcpDraft())
            drainOutbox()
        } else if (sendPrompt(prompt)) saveDraft(target!!, prompt)
    }

    private fun sendPrompt(prompt: AcpDraft, steer: Boolean = false) = command(buildJsonObject {
        put("type", "prompt")
        put("promptId", prompt.promptId)
        put("text", prompt.text)
        if (session?.supportsQueue == true) put("queue", true)
        if (steer) {
            put("steer", true)
            session?.meta?.number("turnCount")?.let { put("turnCount", it) }
        }
    }, prompt.files)

    private fun saveOutbox(value: AcpOutbox) {
        outbox = value
        target?.let { drafts.save(it, draft, value) }
    }

    private fun drainOutbox() {
        val head = outbox.waiting.firstOrNull() ?: return
        if (!ready || pending != null || outbox.paused || outbox.sending != null || session?.canPrompt != true) return
        if (sendPrompt(head)) saveOutbox(outbox.copy(sending = head.promptId))
        else saveOutbox(outbox.copy(paused = true))
    }

    private fun confirmPrompt() {
        if (outbox.sending != null) {
            saveOutbox(AcpOutbox(outbox.waiting.drop(1)))
        } else saveDraft(target!!, AcpDraft())
        if (pending == "prompt") clearCommand()
    }

    fun removeQueued(promptId: String) {
        if (pending != null) return
        if (outbox.waiting.any { it.promptId == promptId }) {
            val kept = outbox.waiting.filterNot { it.promptId == promptId }
            saveOutbox(AcpOutbox(kept, outbox.paused && kept.isNotEmpty(), outbox.sending?.takeUnless { it == promptId }))
        } else if (session?.queuedMessages?.any { it.promptId == promptId } == true) queueCommand("remove", promptId)
    }

    fun resumeQueue() {
        if (!ready || pending != null || !queuePaused) return
        if (session?.queuePaused == true) {
            queueCommand("resume", session?.queuedMessages?.firstOrNull()?.promptId ?: return)
        } else {
            saveOutbox(outbox.copy(paused = false, sending = null))
            drainOutbox()
        }
    }

    private fun queueCommand(action: String, promptId: String) = command(buildJsonObject {
        put("type", "queue")
        put("action", action)
        put("promptId", promptId)
    })

    fun stop() {
        if ((session?.busy == true || session?.request != null) && command(message("cancel")) && outbox.waiting.isNotEmpty()) {
            saveOutbox(outbox.copy(paused = true))
        }
    }

    fun seen() {
        val chat = session ?: return
        if (ready && chat.status == "done") enqueue(message("seen").with("sessionId", JsonPrimitive(chat.id)))
    }

    fun change(control: JsonObject, value: kotlinx.serialization.json.JsonElement) {
        if (session?.canPrompt == true && control in session!!.controls) command(controlChange(control, value))
    }

    fun permission(request: JsonObject, option: JsonObject?) {
        if (session?.permission != request || (option != null && option !in request.rows("options"))) return
        command(buildJsonObject {
            put("type", "permission")
            put("requestId", request.string("requestId"))
            if (option == null) put("cancelled", true) else put("optionId", option.string("optionId"))
        })
    }

    fun answer(request: JsonObject, content: JsonObject?) {
        if (session?.request != request || session?.question != request) return
        command(buildJsonObject {
            put("type", "question")
            put("requestId", request.string("requestId"))
            put("action", if (content == null) "decline" else "accept")
            if (content != null) put("content", content)
        })
    }

    private fun command(data: JsonObject, files: List<UploadFile> = emptyList()): Boolean {
        val chat = session ?: return false
        if (!ready || pending != null) return false
        val id = newId()
        val request = data.with("sessionId", JsonPrimitive(chat.id)).with("commandId", JsonPrimitive(id))
        if (!enqueue(request, files)) {
            notice = "Couldn’t send. Try again."
            return false
        }
        commandStarted = System.nanoTime()
        commandId = id
        pending = data.string("type")
        notice = null
        return true
    }

    private fun clearCommand() {
        // A disconnect is not proof of failure. Wait for the hello to
        // reconcile a dispatched follow-up, and never retry it on its own.
        if (outbox.sending != null) saveOutbox(outbox.copy(paused = true))
        pending = null
        commandId = null
        fileProgress = 0f
    }

    private fun clearImages() {
        images.values.forEach { it.result.complete(null) }
        images.clear()
    }

    suspend fun image(asset: String = "", uri: String = ""): ByteArray? {
        val id = target?.id ?: return null
        if (!ready || (asset.isBlank() && uri.isBlank())) return null
        val key = newId()
        val transfer = ImageTransfer()
        images[key] = transfer
        try {
            if (!enqueue(buildJsonObject {
                put("type", "image")
                put("sessionId", id)
                put("key", key)
                put("asset", asset)
                put("uri", uri)
            })) return null
            return withTimeoutOrNull(45_000) { transfer.result.await() }
        } finally {
            images.remove(key)
        }
    }

    private suspend fun receive(event: JsonObject) {
        val type = event.string("type")
        val chat = target
        when (type) {
            "directory" -> {
                val index = AcpDirectory.from(event)
                listing = index
                directory = drafts.restore(index)
                if (!connected && chat != null && !closed) {
                    opening = true
                    openedAt = System.nanoTime()
                    enqueue(chat.open(create = false))
                }
                connected = true
                return
            }
            "history" -> {
                if (event.string("key") != historyKey) return
                history = event.rows("sessions").map { Conversation.from(it) }
                readingHistory = false
                notice = event.string("error").ifBlank { null }
                return
            }
            "pong" -> return
        }
        if (chat == null) return
        val fields = event.obj("session") ?: event.obj("snapshot")
        if ((fields?.string("id") ?: event.string("sessionId")) != chat.id) return
        when (type) {
            "dropped" -> throw IOException("Subscription ended")
            "placement" -> notice = event.string("error")
            "configured" -> {
                opening = false
                notice = event.string("error").ifBlank { null }
            }
            "session.closed", "gone" -> {
                closed = true
                opening = false
                clearCommand()
                notice = "This session is no longer live."
            }
            "image" -> images[event.string("key")]?.let { transfer ->
                withContext(Dispatchers.Default) { transfer.receive(event) }
            }
            "error" -> {
                if (!opening && event.string("commandId") != commandId) return
                if (pending == "prompt" && outbox.sending == null) saveDraft(chat, draft.copy(promptId = null))
                if (opening) closed = true
                opening = false
                clearCommand()
                notice = event.string("error").ifBlank { "Request failed" }
            }
            "ack" -> if (event.string("commandId") == commandId) {
                if (pending == "prompt") confirmPrompt() else clearCommand()
            }
            "hello", "session.snapshot", "session.delta" -> {
                val old = session
                val next = withContext(Dispatchers.Default) {
                    if (fields != null) AcpSession.snapshot(fields, chat.id) else requireNotNull(old).patch(event)
                }
                if (target?.id != chat.id) return
                if (type == "hello") {
                    opening = event.flag("initializing")
                    if (event.string("warning").isNotBlank()) notice = event.string("warning")
                }
                session = next
                if (next.paneChanged) {
                    val summary = Conversation.from(next.meta, live = true)
                    if (summary != chat) {
                        target = summary
                        if (!draft.empty || outbox.waiting.isNotEmpty()) drafts.save(summary, draft, outbox)
                    }
                }
                closed = next.meta.flag("disconnected")
                if (closed) notice = "The agent disconnected."
                val sent = outbox.sending ?: draft.promptId
                if (sent != null && next.containsPrompt(sent)) confirmPrompt()
                if (outbox.waiting.isNotEmpty() && (next.status in listOf("cancelling", "error") || event.string("stopReason") == "cancelled")) {
                    saveOutbox(outbox.copy(paused = true))
                } else if (type == "hello" && outbox.sending != null) {
                    notice = "Queued send wasn’t confirmed. Check the conversation before resuming."
                }
            }
        }
        drainOutbox()
    }
}
