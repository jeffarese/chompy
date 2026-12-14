package com.jeffarese.rexmobile.acp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

internal fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull == true
internal fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.longOrNull
internal fun JsonObject.obj(key: String) = get(key) as? JsonObject
internal fun JsonObject.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
internal fun JsonObject.with(key: String, value: JsonElement) = JsonObject(this + (key to value))
internal fun newId() = UUID.randomUUID().toString()

internal data class AcpAgent(val id: String, val name: String, val accent: String, val lazy: Boolean)

internal data class Conversation(
    val id: String,
    val agent: String,
    val cwd: String,
    val title: String = "",
    val acpId: String = "",
    val updatedAt: Long = 0,
    val status: String = "",
    val activity: String = "",
    val model: String = "",
    val live: Boolean = false,
    val warmup: Boolean = false,
    val hasDraft: Boolean = false,
    val machine: String = "",
    val mirrored: Boolean = false,
    val ownerSessionId: String = "",
) {
    val identity get() = Triple(machine to agent, cwd, acpId.ifEmpty { id })
    val localFolder get() = if (machine.isEmpty()) cwd else "~"

    fun open(create: Boolean, spaceName: String? = null) = buildJsonObject {
        put("type", "open")
        put("sessionId", id)
        put("agent", agent)
        put("cwd", cwd)
        if (machine.isNotBlank()) put("machine", machine)
        if (ownerSessionId.isNotBlank()) put("ownerSessionId", ownerSessionId)
        if (create && !mirrored) {
            put("create", true)
            if (acpId.isNotBlank()) put("resumeAcpId", acpId)
            else if (spaceName != null) put("spaceName", spaceName)
        }
    }

    companion object {
        fun new(agent: String, folder: String) = Conversation("mobile_${newId()}", agent, folder)
        fun from(row: JsonObject, live: Boolean = row.flag("live")) = Conversation(
            row.string("id"), row.string("agentId"), row.string("cwd"), row.string("title"),
            row.string("acpSessionId"), row.number("updatedAt") ?: 0L, row.string("status"),
            row.string("activity"), row.string("model"), live && !row.flag("disconnected"),
            row.string("machine").isBlank() && row.string("id").startsWith("mobile_") &&
                row.number("turnCount") == 0L && !row.flag("resumed"),
            machine = row.string("machine"), mirrored = row.flag("mirrored"), ownerSessionId = row.string("ownerSessionId"),
        )
    }
}

internal data class AcpDirectory(
    val home: String,
    val version: String,
    val settings: JsonObject,
    val agents: List<AcpAgent>,
    val conversations: List<Conversation>,
) {
    fun agent(id: String?) = agents.firstOrNull { it.id == id }

    companion object {
        fun from(data: JsonObject): AcpDirectory {
            val settings = data.obj("settings") ?: JsonObject(emptyMap())
            val agents = data.rows("agents").map {
                AcpAgent(it.string("id"), it.string("name"), it.string("accent"), it.flag("lazy"))
            }.filter { it.id.isNotBlank() }.distinctBy { it.id }
                .sortedByDescending { it.id == settings.string("defaultAgent") }
            val live = data.rows("sessions").map { Conversation.from(it, live = true) }
            val history = data.rows("history").map { Conversation.from(it, live = false) }
            // Only history entries are deduplicated. Two panes may legitimately
            // have different live subscriptions to the same adapter history.
            val active = live.filter { it.live }.sortedByDescending { it.updatedAt }
            val known = active.map { it.identity }.toSet()
            val past = (history + live.filterNot { it.live })
                .filter { it.acpId.isNotEmpty() && it.identity !in known }
                .sortedByDescending { it.updatedAt }.distinctBy { it.identity }
            return AcpDirectory(data.string("home"), data.string("version"), settings, agents, active + past)
        }
    }
}

// Keep old revisions immutable for Compose. A streaming row normally changes
// just the last page, even in a chat with thousands of completed messages.
private const val PAGE_SIZE = 64
private class TranscriptItems private constructor(
    private val pages: List<List<JsonObject>>,
    override val size: Int,
) : AbstractList<JsonObject>(), RandomAccess {
    constructor(items: List<JsonObject>) : this(items.chunked(PAGE_SIZE), items.size)

    override fun get(index: Int) = pages[index / PAGE_SIZE][index % PAGE_SIZE]

    fun patch(changes: List<JsonObject>): TranscriptItems {
        if (changes.isEmpty()) return this
        val next = pages.toMutableList()
        var count = size
        var pageIndex = -1
        var page = mutableListOf<JsonObject>()
        // A single event can append and edit several non-adjacent rows.
        for (row in if (changes.size == 1) changes else changes.sortedBy { it.number("index") }) {
            val position = requireNotNull(row.number("index"))
            require(position in 0..count.toLong() && row.string("id").isNotEmpty())
            val index = position.toInt()
            if (index / PAGE_SIZE != pageIndex) {
                pageIndex = index / PAGE_SIZE
                page = next.getOrNull(pageIndex)?.toMutableList() ?: ArrayList(PAGE_SIZE)
                if (pageIndex == next.size) next.add(page) else next[pageIndex] = page
            }
            val slot = index % PAGE_SIZE
            val old = page.getOrNull(slot)
            require(old == null || (row.string("id") == old.string("id") && row.string("type") == old.string("type")))
            val updated = when {
                "outputOffset" in row -> {
                    require(row.string("type") == "tool" && "textOffset" !in row)
                    row.appendSuffix(old, "output", "outputOffset")
                }
                "textOffset" in row -> {
                    require(row.string("type") == "assistant" || row.string("type") == "thought")
                    row.appendSuffix(old, "text", "textOffset")
                }
                else -> row
            }
            if (old == null) { page.add(updated); count++ } else page[slot] = updated
        }
        return TranscriptItems(next, count)
    }

    private fun JsonObject.appendSuffix(old: JsonObject?, field: String, offset: String): JsonObject {
        // Both Node and Kotlin count UTF-16 code units, including surrogate pairs.
        val previous = requireNotNull(old?.get(field) as? JsonPrimitive)
        val suffix = requireNotNull(get(field) as? JsonPrimitive)
        require(previous.isString && suffix.isString && number(offset) == previous.content.length.toLong())
        val merged = if (suffix.content.isEmpty()) previous else JsonPrimitive(previous.content + suffix.content)
        return JsonObject(toMutableMap().apply { remove(offset); put(field, merged) })
    }
}

/**
 * The compact 1.4 stream is an indexed patch log. An absent field means
 * unchanged, while an explicit null clears the old value (including approvals).
 * On any gap discard this stream and wait for an authoritative hello.
 */
internal class AcpSession private constructor(
    val meta: JsonObject,
    private val transcript: TranscriptItems,
    val paneChanged: Boolean = true,
    // Row types and indices stay fixed until an authoritative snapshot.
    val snapshotKey: Any = Any(),
) {
    val items: List<JsonObject> get() = transcript
    val id = meta.string("id")
    val revision = requireNotNull(meta.number("revision"))
    val status = meta.string("status")
    val permission = meta.obj("pendingPermission")
    val question = meta.obj("pendingQuestion")
    val request get() = permission ?: question
    val plan by lazy { meta.obj("plan")?.rows("entries").orEmpty() }
    val controls by lazy { meta.rows("controls") }
    val supportsQueue get() = meta["promptQueue"] is JsonArray
    val queuePaused get() = meta.flag("queuePaused")
    val queuedMessages by lazy {
        meta.rows("promptQueue").map { row ->
            QueuedMessage(row.string("promptId"), row.string("text"),
                (row["files"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        }
    }

    fun containsPrompt(id: String) = queuedMessages.any { it.promptId == id } || items.any { it.string("promptId") == id }

    val busy get() = status == "working" || status == "cancelling" || meta.number("workingSince") != null
    val ready get() = !meta.flag("disconnected") && status != "closed" && status != "starting" && status != "cancelling"
    val canPrompt get() = ready && !busy && request == null
    val canSteer get() = ready && busy && request == null && meta.flag("supportsSteering")

    fun patch(event: JsonObject): AcpSession {
        require(event.string("sessionId") == id)
        val delta = requireNotNull(event.obj("delta"))
        require("id" !in delta || delta.string("id") == id)
        require(delta.number("revision") == revision + 1)
        val next = transcript.patch(delta.rows("items"))
        // The busy header replaces the usage meter. Keep exact values in
        // the stream, but only invalidate controls when visible state changes.
        var paneChanged = next.size != items.size || (request != null && next !== transcript)
        val fields = meta.toMutableMap()
        for ((key, value) in delta) {
            if (key == "items" || meta[key] == value) continue
            fields[key] = value
            if (key != "revision" && key != "updatedAt" && !(key == "usage" && busy)) paneChanged = true
        }
        return AcpSession(JsonObject(fields), next, paneChanged, snapshotKey)
    }

    companion object {
        fun snapshot(fields: JsonObject, id: String): AcpSession {
            require(fields.string("id") == id)
            val items = fields.rows("items")
            items.forEachIndexed { index, item ->
                require(item.number("index") == index.toLong() && item.string("id").isNotBlank())
            }
            return AcpSession(JsonObject(fields - "items"), TranscriptItems(items))
        }
    }
}

internal data class QueuedMessage(val promptId: String, val text: String, val files: List<String>)

internal fun controlChange(control: JsonObject, value: JsonElement): JsonObject {
    require(control.rows("choices").any { it["value"] == value })
    return buildJsonObject {
        when (control.string("type")) {
            "mode" -> { put("type", "mode"); put("modeId", value) }
            "model" -> { put("type", "model"); put("modelId", value) }
            else -> {
                put("type", "config")
                put("configId", control.string("id").also { require(it.isNotBlank()) })
                put("value", value)
            }
        }
    }
}
