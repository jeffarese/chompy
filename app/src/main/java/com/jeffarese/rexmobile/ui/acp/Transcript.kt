package com.jeffarese.rexmobile.ui.acp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.util.Locale

internal data class ChatRowGroup(val start: Int, val end: Int, val work: Boolean)

internal fun groupChat(items: List<JsonObject>, fold: Boolean): List<ChatRowGroup> = buildList {
    fun work(i: Int) = when (items[i].string("type")) { "thought", "tool" -> true; else -> false }
    var i = 0
    while (i < items.size) {
        val start = i
        val group = fold && work(i)
        i++
        if (group) while (i < items.size && work(i)) i++
        add(ChatRowGroup(start, i, group))
    }
}

internal fun duration(ms: Long): String = when {
    ms < 50 -> "<50 ms"
    ms < 1000 -> "$ms ms"
    ms < 60_000 -> String.format(Locale.US, "%.1f s", ms / 1000.0)
    else -> "${ms / 60_000}m ${ms / 1000 % 60}s"
}

@Composable
internal fun Transcript(client: AcpClient, session: AcpSession, agent: String) {
    val viewer = remember(client, session.id) { MediaViewer(client) }
    val fold = style.enabled("foldWork")
    val rows = remember(session.snapshotKey, session.items.size, fold) { groupChat(session.items, fold) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = rows.size)
    val follow = style.enabled("autoScroll")
    var atEnd by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val timeline = style.get("chatStyle") == "spine"
    val gap = style.gap

    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (moving, forward) ->
            if (moving || !forward) atEnd = !forward
        }
    }
    // A changed revision need not change layout. Only follow when a new
    // line, image or row actually pushes the bottom out of the viewport.
    LaunchedEffect(list, follow) {
        if (follow) snapshotFlow {
            if (atEnd && !list.isScrollInProgress && list.canScrollForward) list.layoutInfo.totalItemsCount else 0
        }.collect { count ->
            if (count > 0 && atEnd && !list.isScrollInProgress) list.scrollToItem(count - 1)
        }
    }
    LaunchedEffect(session.status, client.ready, list.canScrollForward) {
        if (client.ready && !list.canScrollForward && session.status == "done") client.seen()
    }

    CompositionLocalProvider(LocalMedia provides viewer) {
        LazyColumn(
            state = list, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.start }, contentType = { _, row ->
                if (row.work) "work" else session.items[row.start].string("type")
            }) { _, row ->
                Row(Modifier.fillMaxWidth()) {
                    if (timeline) Box(Modifier.padding(end = 11.dp, top = 12.dp).size(7.dp)
                        .background(if (row.work) Rex.textDim else style.accent, CircleShape))
                    Box(Modifier.weight(1f)) {
                        if (row.work) {
                            WorkGroup(client, row)
                        } else {
                            val item = currentItem(client, row.start) ?: return@Box
                            when (item.string("type")) {
                                "user" -> UserMessage(item)
                                "assistant" -> AgentMessage(item, agent, session.meta.string("agentId")) { text ->
                                    val quote = text.trim().lines().joinToString("\n") { "> $it" }
                                    client.edit(client.draft.copy(text = "$quote\n\n${client.draft.text}"))
                                }
                                "tool", "thought" -> WorkStep(item)
                                "answer" -> AnswerHistory(item)
                                else -> Notice(item)
                            }
                        }
                    }
                }
            }
            item("bottom") {
                if (session.status == "working" && session.items.lastOrNull()?.string("type") == "user") {
                    Text("Working…", color = Rex.textDim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 5.dp))
                } else Spacer(Modifier.height(1.dp))
            }
        }
        if (!atEnd || !follow && list.canScrollForward) {
            Box(Modifier.fillMaxSize().padding(bottom = 5.dp), contentAlignment = Alignment.BottomCenter) {
                Chip("Latest", Icons.Outlined.ArrowDownward, active = true) {
                    scope.launch {
                        list.scrollToItem(rows.size)
                        atEnd = true
                    }
                }
            }
        }
        MediaDialogs(viewer)
    }
}

@Composable
private fun UserMessage(item: JsonObject) {
    val text = item.string("text")
    Box(Modifier.fillMaxWidth().padding(start = 26.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.clip(RoundedCornerShape(19.dp, 19.dp, 5.dp, 19.dp))
                .background(style.accent.copy(if (Rex.palette.dark) .15f else .10f)).padding(horizontal = 15.dp, vertical = 11.dp),
        ) {
            if (text.isNotBlank()) SelectionContainer {
                Text(text, color = Rex.text, fontSize = style.size.sp, lineHeight = 1.42.em,
                    fontFamily = if (style.console) Rex.mono else null)
            }
            MediaRows(item)
            if (item.flag("steered")) Text("Sent to current turn", color = Rex.textDim, fontSize = 12.sp,
                modifier = Modifier.padding(top = 5.dp))
            if (text.isNotBlank()) Box(Modifier.align(Alignment.End)) {
                CopyAction(text, "Copy your message")
            }
        }
    }
}

@Composable
private fun AgentMessage(item: JsonObject, label: String, agentId: String, onQuote: (String) -> Unit) {
    val text = item.string("text")
    var timing by remember { mutableStateOf(false) }
    val elapsed = item.number("turnMs")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AgentIcon(agentId, 20.dp)
            Text(label, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = Rex.textDim, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 7.dp))
            if (style.enabled("showTimings") && elapsed != null) {
                Text(duration(elapsed), color = Rex.textDim, fontSize = 12.sp,
                    modifier = Modifier.clip(CircleShape).clickable { timing = true }.padding(7.dp))
            }
            if (text.isNotBlank()) {
                IconButton(onClick = { onQuote(text) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.FormatQuote, "Quote reply", tint = Rex.textDim, modifier = Modifier.size(18.dp))
                }
                CopyAction(text)
            }
        }
        Markdown(text)
        MediaRows(item)
    }
    if (timing && elapsed != null) ChatSheet("Response timing", { timing = false }) {
        item.number("firstTextMs")?.let { Text("First text in ${duration(it)}", color = Rex.textDim) }
        Text("Completed in ${duration(elapsed)}", color = Rex.text)
    }
}

// Only composed rows subscribe. Older messages keep the same JsonObject
// across patches, so typing and streaming do not rebuild their Markdown.
@Composable
private fun currentItem(client: AcpClient, index: Int): JsonObject? =
    remember(client, index) {
        derivedStateOf(referentialEqualityPolicy()) { client.session?.items?.getOrNull(index) }
    }.value

internal data class WorkSummary(val title: String, val issue: Boolean)

internal fun workSummary(items: List<JsonObject>, row: ChatRowGroup): WorkSummary {
    var running = false
    var issue = false
    var approval = false
    for (index in row.start until row.end) {
        val item = items.getOrNull(index) ?: break
        when (item.string("status")) {
            "running", "pending" -> running = true
            "error" -> issue = true
            "ask" -> approval = true
        }
        if (item.string("type") == "thought" && item.number("endedAt") == null) running = true
    }
    val title = when {
        approval -> "Waiting for approval"
        running -> "Working"
        issue -> "Work with errors"
        else -> "Worked"
    }
    return WorkSummary(title, issue)
}

@Composable
private fun WorkGroup(client: AcpClient, row: ChatRowGroup) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    val count = row.end - row.start
    val (title, issue) = remember(client, row) {
        derivedStateOf(structuralEqualityPolicy()) { workSummary(client.session?.items.orEmpty(), row) }
    }.value
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                if (expanded) "Collapse work" else "Show work", tint = Rex.textDim, modifier = Modifier.size(17.dp))
            Text(title, fontSize = 13.sp, color = if (issue) Rex.palette.readable(Rex.error) else Rex.textDim,
                fontWeight = FontWeight.Medium)
            Text("·  $count ${if (count == 1) "step" else "steps"}", fontSize = 13.sp, color = Rex.textDim)
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 9.dp)) {
                if (count > 12 && !more) TextButton(onClick = { more = true }) {
                    Text("Show ${count - 12} earlier steps", color = style.accent)
                }
                val start = if (more) row.start else maxOf(row.start, row.end - 12)
                for (index in start until row.end) key(index) {
                    currentItem(client, index)?.let { WorkStep(it) }
                }
            }
        }
    }
}

@Composable
private fun WorkStep(item: JsonObject) {
    val thought = item.string("type") == "thought"
    val status = item.string("status")
    val kind = item.string("kind")
    val verb = if (thought) "Thought" else item.string("verb").ifBlank { item.string("title").ifBlank { "Tool" } }
    val detail = if (thought) item.string("text") else item.string("target").ifBlank { item.string("title").takeUnless { it == verb }.orEmpty() }
    val icon = when {
        thought -> Icons.Outlined.Psychology
        status == "error" -> Icons.Outlined.ErrorOutline
        status == "ask" -> Icons.Outlined.Shield
        kind == "edit" -> Icons.Outlined.Edit
        kind == "read" -> Icons.Outlined.Description
        kind == "search" -> Icons.Outlined.Search
        kind == "fetch" -> Icons.Outlined.Language
        else -> Icons.Outlined.Terminal
    }
    val stats = item.obj("diffStats")
    val color = when (status) {
        "error" -> Rex.palette.readable(Rex.error)
        "running", "pending", "ask" -> style.accent
        else -> Rex.textDim
    }
    val foldThought = style.enabled("foldThinking")
    var expanded by rememberSaveable(foldThought) { mutableStateOf(thought && !foldThought) }
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 40.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(icon, status.ifEmpty { null }, tint = color, modifier = Modifier.size(16.dp))
            Text(verb, fontSize = 13.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 112.dp))
            Text(detail.take(360).replace('\n', ' '), fontSize = 12.sp, color = cardDetail, fontFamily = if (thought) null else Rex.mono,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (stats != null && item.rows("diffs").isNotEmpty()) DiffCounts(stats)
            Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, null, tint = Rex.textDim, modifier = Modifier.size(15.dp))
        }
        if (expanded) {
            Column(Modifier.padding(start = 7.dp, bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (thought) Markdown(detail) else {
                    if (detail.isNotEmpty() && item.rows("diffs").none { it.string("path") == detail }) SelectionContainer {
                        Text(detail, color = Rex.text, fontFamily = Rex.mono, fontSize = 13.sp)
                    }
                    item.rows("diffs").forEach { DiffView(it) }
                    val output = item.string("output")
                    if (output.isNotBlank()) CodeBlock(output, "Output")
                    val info = listOfNotNull(
                        status.takeIf { it.isNotBlank() && it != "done" }?.replaceFirstChar { it.uppercase() },
                        item.number("exitCode")?.let { "Exit $it" },
                        item.string("approved").takeIf { it.isNotBlank() }?.let { "Approval · $it" },
                        item.number("took")?.takeIf { style.enabled("showTimings") }?.let(::duration),
                    )
                    if (info.isNotEmpty()) Text(info.joinToString("  ·  "), color = color, fontSize = 12.sp)
                }
                MediaRows(item)
            }
        }
    }
}

@Composable
private fun AnswerHistory(item: JsonObject) {
    val rows = item.rows("answers")
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().panel(14.dp).clickable { expanded = !expanded }.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Checklist, null, tint = style.accent, modifier = Modifier.size(17.dp))
            Text(when (rows.size) { 0 -> "Skipped questions"; 1 -> "Your answer"; else -> "${rows.size} answers" },
                color = Rex.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(if (expanded) "" else rows.joinToString("  ·  ") { it.string("answer") }, color = Rex.textDim,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (rows.isNotEmpty()) Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, null,
                tint = Rex.textDim, modifier = Modifier.size(15.dp))
        }
        if (expanded) for (answer in rows) {
            Text(answer.string("prompt"), color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Text(answer.string("answer"), color = Rex.text, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Notice(item: JsonObject) {
    val level = item.string("level").ifBlank { item.string("type") }
    val color = when (level) { "error" -> Rex.error; "warning" -> Rex.blocked; else -> style.accent }
    Column(Modifier.fillMaxWidth().panel(14.dp, color).padding(12.dp)) {
        if (item.string("title").isNotBlank()) Text(item.string("title"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = Rex.palette.readable(color))
        if (item.string("text").isNotEmpty()) Text(item.string("text"), fontSize = 14.sp, color = Rex.text)
    }
}
