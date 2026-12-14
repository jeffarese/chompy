package com.jeffarese.rexmobile.ui.acp

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.clipboardImage
import com.jeffarese.rexmobile.ui.readRaw
import com.jeffarese.rexmobile.ui.shrink
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class SlashCommand(val name: String, val description: String, val builtin: Boolean = true)

private val builtins = listOf(
    SlashCommand("model", "Switch model"),
    SlashCommand("effort", "Choose reasoning effort"),
    SlashCommand("mode", "Choose access mode"),
    SlashCommand("agent", "Choose an agent and folder"),
    SlashCommand("resume", "Find a conversation in this folder"),
    SlashCommand("style", "Cycle Reader, Timeline and Console"),
    SlashCommand("fold", "Toggle grouped work steps"),
    SlashCommand("diff", "Switch inline and side by side edits"),
    SlashCommand("clear", "Start a fresh chat with this agent"),
    SlashCommand("settings", "Customize ACP chat"),
)

internal fun commandsFor(chat: AcpSession?, text: String): List<SlashCommand> {
    if (!text.startsWith("/") || text.any { it.isWhitespace() } || text.length > 100) return emptyList()
    val query = text.drop(1).lowercase()
    val actions = builtins.filter { action ->
        action.name !in listOf("model", "effort", "mode") ||
            chat?.controls?.any { it.string("label").equals(action.name, true) } == true
    }
    val remote = chat?.meta?.rows("availableCommands").orEmpty().mapNotNull { data ->
        val name = data.string("name").removePrefix("/")
        if (name.isBlank() || name.any { it.isWhitespace() }) null
        else SlashCommand(name, data.string("description"), builtin = false)
    }
    return (actions + remote).distinctBy { it.name.lowercase() }
        .filter { it.name.contains(query, true) || it.description.contains(query, true) }
        .sortedBy { when {
            it.name.equals(query, true) -> 0
            it.name.startsWith(query, true) -> 1
            it.name.contains(query, true) -> 2
            else -> 3
        } }
}

@Composable
internal fun Composer(
    client: AcpClient, compact: Boolean, hasRequest: Boolean, onSwitch: () -> Unit,
    onHistory: () -> Unit, onSettings: () -> Unit, onNew: () -> Unit, onDraftFocus: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val chat = client.paneSession
    val draft = client.draft
    val look = style
    val busy = chat?.busy == true || hasRequest
    val queued = client.queuedMessages
    val queueing = busy || queued.isNotEmpty()
    val steer = client.canSteer
    val queueOnly = queueing && !steer
    val uploading = client.pending == "prompt"
    var choosing by remember { mutableStateOf<JsonObject?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var resendToQueue by remember { mutableStateOf<Boolean?>(null) }
    var attachMenu by remember { mutableStateOf(false) }

    fun attach(uris: List<Uri>) {
        if (uris.isEmpty() || preparing) return
        if (uris.size + draft.files.size > ACP_FILE_LIMIT) {
            client.notice = "Choose up to eight files."
            return
        }
        preparing = true
        val id = client.target?.id
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    var bytes = draft.files.sumOf { it.bytes.size }
                    uris.map { uri ->
                        val file = shrink(readRaw(context.contentResolver, uri, 24L * 1024 * 1024))
                        bytes += file.bytes.size
                        require(bytes <= ACP_BATCH_LIMIT)
                        file
                    }
                }
                if (id == client.target?.id) client.edit(client.draft.copy(files = client.draft.files + files))
            } catch (_: Exception) {
                ensureActive()
                client.notice = "Couldn’t attach these files. Choose readable files up to 8 MB total."
            } finally { preparing = false }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::attach)
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ACP_FILE_LIMIT), ::attach)
    val commands = remember(chat?.meta?.get("availableCommands"), chat?.controls, draft.text, draft.files.size) {
        if (draft.files.isEmpty()) commandsFor(chat, draft.text) else emptyList()
    }
    fun invoke(action: SlashCommand) {
        if (!action.builtin) {
            client.edit(draft.copy(text = "/${action.name} "))
            return
        }
        if (client.pending != null || !client.connected || busy) return
        focus.clearFocus()
        client.edit(draft.copy(text = ""))
        when (action.name) {
            "model", "effort", "mode" -> choosing = chat?.controls?.firstOrNull {
                it.string("label").equals(action.name, true)
            }
            "agent" -> onSwitch()
            "resume" -> onHistory()
            "settings" -> onSettings()
            "style" -> look.set("chatStyle", when (look.get("chatStyle")) {
                "spine" -> "console"
                "console" -> "reader"
                else -> "spine"
            })
            "fold" -> look.set("foldWork", (!look.enabled("foldWork")).toString())
            "diff" -> look.set("editsView", if (look.get("editsView") == "split") "inline" else "split")
            "clear" -> {
                val target = client.target ?: return
                if (target.machine.isEmpty() && client.directory?.agent(target.agent)?.lazy == false) {
                    client.open(Conversation.new(target.agent, target.cwd))
                } else onNew()
            }
        }
    }
    fun send(forceQueue: Boolean = queueOnly) {
        val exact = commands.firstOrNull { it.builtin && "/${it.name}".equals(draft.text, true) }
        if (exact != null) invoke(exact)
        else if (draft.promptId != null) resendToQueue = forceQueue
        else if (client.canSend && !preparing) {
            if (!queueing) focus.clearFocus()
            client.send(forceQueue)
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 9.dp)
            .panel(23.dp, raised = true).padding(6.dp),
    ) {
        if (queued.isNotEmpty()) MessageQueue(client, queued, compact || hasRequest)
        if (chat != null && chat.plan.isNotEmpty() && !hasRequest && !compact) PlanDock(chat.plan)
        if (draft.files.isNotEmpty() || preparing) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (preparing) CircularProgressIndicator(Modifier.size(18.dp), color = style.accent, strokeWidth = 2.dp)
                draft.files.forEachIndexed { index, file ->
                    Row(Modifier.clip(CircleShape).background(Rex.bg.copy(.52f)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, null, tint = style.accent, modifier = Modifier.size(16.dp))
                        Text(file.name, modifier = Modifier.padding(start = 5.dp).widthIn(max = 146.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = Rex.text, fontSize = 13.sp)
                        ActionIcon(Icons.Outlined.Close, "Remove ${file.name}", enabled = !uploading) {
                            client.edit(draft.copy(files = draft.files.filterIndexed { i, _ -> i != index }))
                        }
                    }
                }
            }
        }
        if (uploading && draft.files.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { client.fileProgress }, color = style.accent, trackColor = Rex.bg,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            )
        }
        if (commands.isNotEmpty() && !busy) {
            Column(Modifier.fillMaxWidth().heightIn(max = if (compact) 92.dp else 175.dp).verticalScroll(rememberScrollState())) {
                for (command in commands) {
                    val name = "/" + command.name
                    Row(Modifier.fillMaxWidth().clickable(enabled = client.ready && client.pending == null) { invoke(command) }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(name, fontFamily = Rex.mono, color = style.accent, fontSize = 14.sp)
                        Text(command.description, color = cardDetail, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        BasicTextField(
            draft.text, { client.edit(draft.copy(text = it)) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Message" }
                .onFocusChanged { if (it.isFocused) onDraftFocus() }
                .onPreviewKeyEvent {
                    if (it.key == Key.Enter && (it.isCtrlPressed || it.isMetaPressed) && it.type == KeyEventType.KeyDown) {
                        send()
                        true
                    } else false
                }.padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 11.dp),
            readOnly = uploading, maxLines = when { compact || hasRequest -> 2; else -> 5 },
            textStyle = TextStyle(color = Rex.text, fontSize = style.size.sp, lineHeight = (style.size * 1.35).sp),
            cursorBrush = SolidColor(style.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            decorationBox = { input ->
                Box {
                    if (draft.text.isEmpty()) Text(when { steer -> "Message the current turn…"; queueing -> "Queue a follow-up…"; else -> "Ask anything…" },
                        fontSize = style.size.sp, color = cardDetail, maxLines = 1)
                    input()
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                ActionIcon(Icons.Outlined.AttachFile, "Add attachments", enabled = !preparing && !uploading) { attachMenu = true }
                DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                    DropdownMenuItem(text = { Text("Photos") }, leadingIcon = { Icon(Icons.Outlined.Image, null) }, onClick = {
                        attachMenu = false
                        photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                    DropdownMenuItem(text = { Text("Files") }, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) }, onClick = {
                        attachMenu = false
                        picker.launch(arrayOf("*/*"))
                    })
                    DropdownMenuItem(text = { Text("Paste image") }, leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) }, onClick = {
                        attachMenu = false
                        val uri = clipboardImage(context)
                        if (uri == null) client.notice = "No image on the clipboard." else attach(listOf(uri))
                    })
                }
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (chat == null || chat.controls.isEmpty()) {
                    Text(if (client.opening) "Starting agent…" else chat?.meta?.string("model").orEmpty(), fontSize = 13.sp,
                        color = Rex.textDim, modifier = Modifier.widthIn(max = 175.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else for (control in chat.controls) {
                    val plan = control.string("type") == "plan"
                    val enabled = client.ready && chat.canPrompt && client.pending == null
                    val value = control["currentValue"]
                    val label = control.string("label")
                    val name = control.rows("choices").firstOrNull { it["value"] == value }?.string("name")?.ifBlank { null }
                    val display = when {
                        plan -> "Plan"
                        label == "Effort" -> name?.replaceFirstChar(Char::uppercase) ?: label
                        label in listOf("Model", "Mode") -> name ?: label
                        else -> if (control.string("currentValue") in listOf("true", "false")) label else "$label · ${name ?: "Choose"}"
                    }
                    val active = plan && control.string("currentValue") == "plan" || control.flag("currentValue")
                    val color = when { !enabled -> Rex.textDim; active -> style.accent; else -> Rex.text }
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(if (active) style.accent.copy(.14f) else Color.Transparent)
                            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Change $label") {
                                if (plan) client.change(control, JsonPrimitive(if (active) "default" else "plan"))
                                else choosing = control
                            }.semantics { contentDescription = "$label, $display" }
                            .heightIn(min = 40.dp).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (plan) Icon(Icons.Outlined.Checklist, null, tint = color, modifier = Modifier.size(16.dp))
                        Text(display, fontSize = 13.sp, color = color, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 126.dp))
                        if (!plan) Icon(Icons.Outlined.ExpandMore, null, tint = Rex.textDim, modifier = Modifier.size(14.dp))
                    }
                }
            }
            if (busy) ActionIcon(Icons.Outlined.Stop, "Stop turn", client.ready && client.pending == null, Rex.text, client::stop)
            val enabled = client.canSend && !preparing
            if (steer) Text("Queue", color = if (enabled) style.accent else Rex.textFaint, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.clip(CircleShape)
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Queue message") { send(forceQueue = true) }
                    .padding(horizontal = 10.dp, vertical = 13.dp))
            Box(Modifier.padding(start = 3.dp).clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button) { send() }.padding(3.dp),
                contentAlignment = Alignment.Center) {
                val color = if (enabled) style.onAccent else Rex.textFaint
                Row(Modifier.defaultMinSize(minWidth = 38.dp, minHeight = 38.dp)
                    .background(if (enabled) style.accent else Rex.text.copy(.09f), CircleShape)
                    .padding(horizontal = if (queueOnly) 12.dp else 0.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (queueOnly) Text("Queue", fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        color = color, maxLines = 1, modifier = Modifier.padding(end = 4.dp))
                    if (uploading || client.pending == "cancel") {
                        CircularProgressIndicator(Modifier.size(17.dp), color = style.accent, strokeWidth = 2.dp)
                    } else Icon(Icons.Outlined.ArrowUpward,
                        when { steer -> "Send now"; queueOnly -> "Queue message"; else -> "Send message" }, tint = color,
                        modifier = Modifier.size(if (queueOnly) 18.dp else 23.dp))
                }
            }
        }
    }
    choosing?.let { control ->
        ControlPicker(control, { choosing = null }) { value ->
            client.change(control, value)
            choosing = null
        }
    }
    if (resendToQueue != null) AlertDialog(
        onDismissRequest = { resendToQueue = null },
        title = { Text("Send again?") },
        text = { Text("The last send wasn’t confirmed. Check the conversation to avoid sending it twice.") },
        confirmButton = { TextButton(onClick = { client.send(forceQueue = resendToQueue == true); resendToQueue = null }) { Text("Send again") } },
        dismissButton = { TextButton(onClick = { resendToQueue = null }) { Text("Keep draft") } },
        containerColor = Rex.surface,
    )
}

@Composable
private fun MessageQueue(client: AcpClient, messages: List<QueuedMessage>, compact: Boolean) {
    val enabled = client.ready && client.pending == null
    val paused = client.queuePaused
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Rex.bg.copy(.36f))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = when {
                paused -> "Queue paused"
                client.paneSession?.supportsQueue == true -> "Queued"
                else -> "Queued here"
            }
            Text("$label · ${messages.size}",
                fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (paused) Rex.blocked else style.accent,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (paused) TextButton(onClick = client::resumeQueue, enabled = enabled) { Text("Resume") }
        }
        Column(Modifier.heightIn(max = if (compact) 44.dp else 88.dp).verticalScroll(rememberScrollState())) {
            messages.forEachIndexed { index, message ->
                val label = (listOf(message.text.replace('\n', ' ')) + message.files).filter { it.isNotBlank() }.joinToString(" · ")
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${index + 1}", color = Rex.textDim, fontSize = 12.sp)
                    Text(label, color = Rex.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    ActionIcon(Icons.Outlined.Close, "Remove queued message ${index + 1}", enabled) {
                        client.removeQueued(message.promptId)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanDock(entries: List<JsonObject>) {
    var expanded by remember { mutableStateOf(false) }
    val done = entries.count { it.string("status") == "completed" }
    val current = entries.firstOrNull { it.string("status") == "in_progress" }
        ?: entries.firstOrNull { it.string("status") != "completed" }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Rex.bg.copy(.36f))) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(Icons.Outlined.Checklist, null, tint = style.accent, modifier = Modifier.size(18.dp))
            Text("Plan  $done/${entries.size}", color = Rex.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.size(43.dp, 4.dp).background(Rex.divider, CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(done / entries.size.toFloat()).background(style.accent, CircleShape))
            }
            Text(if (expanded) "" else current?.string("content") ?: "Complete", color = Rex.textDim,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "Collapse plan" else "Show plan", tint = Rex.textDim, modifier = Modifier.size(16.dp))
        }
        if (expanded) Column(Modifier.heightIn(max = 164.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            for (step in entries) {
                val finished = step.string("status") == "completed"
                val active = step.string("status") == "in_progress"
                Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (finished) Icons.Outlined.Check else if (active) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked,
                        step.string("status"), tint = if (finished || active) style.accent else Rex.textDim, modifier = Modifier.size(15.dp))
                    Text(step.string("content"), fontSize = 14.sp, color = if (active) Rex.text else Rex.textDim,
                        modifier = Modifier.padding(start = 9.dp))
                }
            }
        }
    }
}

@Composable
private fun ControlPicker(control: JsonObject, dismiss: () -> Unit, choose: (kotlinx.serialization.json.JsonElement) -> Unit) {
    var query by remember { mutableStateOf("") }
    var older by remember { mutableStateOf(false) }
    val choices = control.rows("choices")
    val label = control.string("label")
    val filtered = choices.filter { row ->
        if (query.isBlank()) older || !row.flag("older")
        else listOf("name", "description", "group", "value").any { row.string(it).contains(query.trim(), true) }
    }
    ChatSheet(label, dismiss) {
        if (choices.size > 6) SearchInput(query, "Search ${label.lowercase()}") { query = it }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (filtered.isEmpty()) item { Label("No matching choices") }
            filtered.groupBy { it.string("group") }.forEach { (group, rows) ->
                if (group.isNotEmpty()) item { Label(group) }
                items(rows) { row ->
                    val active = row["value"] == control["currentValue"]
                    Row(
                        Modifier.fillMaxWidth().panel(14.dp, if (active) style.accent else Color.Transparent, raised = true)
                            .clickable { row["value"]?.let(choose) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val name = row.string("name")
                            Text(if (label == "Effort") name.replaceFirstChar(Char::uppercase) else name,
                                color = if (active) style.accent else Rex.text, fontSize = 15.sp,
                                fontWeight = FontWeight.Medium)
                            if (row.string("description").isNotBlank()) Text(row.string("description"), color = Rex.textDim, fontSize = 13.sp)
                        }
                        if (active) Icon(Icons.Outlined.Check, "Current", tint = style.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (!older && query.isBlank() && choices.any { it.flag("older") }) item {
                TextButton(onClick = { older = true }) { Text("Show older models", color = style.accent) }
            }
        }
    }
}
