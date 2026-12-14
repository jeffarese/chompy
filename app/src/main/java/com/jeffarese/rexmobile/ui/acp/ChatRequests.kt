package com.jeffarese.rexmobile.ui.acp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import kotlinx.serialization.json.*

@Composable
internal fun RequestCard(
    client: AcpClient, session: AcpSession, request: JsonObject, maxHeight: Dp,
    collapsed: Boolean, toggle: () -> Unit,
) {
    val permission = session.permission != null
    val focus = LocalFocusManager.current
    val count = session.meta.number(if (permission) "permissionCount" else "questionCount") ?: 1L
    val enabled = client.ready && client.pending == null
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(max = maxHeight)
            .panel(22.dp, style.accent, raised = true).padding(horizontal = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (collapsed) "Expand request" else "Collapse request") {
                focus.clearFocus()
                toggle()
            }.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (permission) Icons.Outlined.Shield else Icons.Outlined.Checklist, null,
                tint = style.accent, modifier = Modifier.size(18.dp))
            Text(if (permission) "Approval needed" else if (request.flag("asynchronous")) "Question available" else "Your input",
                color = Rex.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (count > 1) Text("1 of $count", color = Rex.textDim, fontSize = 12.sp)
            Icon(if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
        }
        // Keep answers alive when the request is collapsed. Only a new request ID
        // resets the form. A choice never becomes a prompt in the chat composer.
        if (permission) {
            if (!collapsed) Approval(client, session, request, enabled)
        } else Question(client, request, enabled, collapsed)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Approval(client: AcpClient, session: AcpSession, request: JsonObject, enabled: Boolean) {
    val tool = request.obj("toolCall")
    val item = session.items.lastOrNull {
        it.string("type") == "tool" && it.string("toolCallId") == request.string("toolCallId")
    }
    val options = request.rows("options")
    val title = tool?.string("title")?.ifBlank { null } ?: item?.string("title") ?: "Review this tool request"
    val input = tool?.get("rawInput")?.takeUnless { it is JsonNull }
    val rawInput = when {
        input is JsonObject && input.size == 1 && input["command"] is JsonPrimitive -> input.string("command")
        input is JsonPrimitive -> input.content
        else -> input?.toString()
    }
    val target = item?.string("target").orEmpty()
    val details = tool?.get("content")?.toString()
    var confirm by remember { mutableStateOf<JsonObject?>(null) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        SelectionContainer {
            Column {
                Text(title, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                listOfNotNull(rawInput, target, details).distinct().filter { it.isNotBlank() && it != title }.forEach { text ->
                    Text(text, color = Rex.text, fontFamily = Rex.mono, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Rex.bg.copy(.52f)).padding(10.dp))
                }
            }
        }
        item?.rows("diffs")?.forEach { DiffView(it) }
        Spacer(Modifier.height(9.dp))
        FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (options.none { it.string("kind").startsWith("reject") }) {
                Chip("Cancel", enabled = enabled) { client.permission(request, null) }
            }
            options.sortedBy { it.string("kind") == "allow_once" }.forEach { option ->
                val kind = option.string("kind")
                val label = option.string("name").ifBlank { option.string("optionId") }
                if (kind == "allow_once") {
                    Primary(label, enabled = enabled) { client.permission(request, option) }
                } else {
                    OutlinedButton(
                        enabled = enabled, onClick = {
                            if (kind.endsWith("_always")) confirm = option else client.permission(request, option)
                        }, shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(label, color = if (enabled) Rex.text else Rex.textFaint, fontSize = 14.sp)
                    }
                }
            }
        }
    }
    confirm?.let { choice ->
        AlertDialog(
            onDismissRequest = { confirm = null }, containerColor = Rex.surface,
            title = { Text("Remember this choice?") },
            text = { Text("${choice.string("name")} may also apply to future requests from this agent.") },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Back") } },
            confirmButton = { TextButton(enabled = enabled, onClick = {
                confirm = null
                client.permission(request, choice)
            }) { Text(choice.string("name")) } },
        )
    }
}

@Composable
private fun ColumnScope.Question(client: AcpClient, request: JsonObject, enabled: Boolean, collapsed: Boolean) {
    val all = request.rows("fields")
    val fields = all.filter { it.string("companion").isBlank() }
    val values = remember { mutableStateMapOf<String, JsonElement>() }
    var page by remember { mutableIntStateOf(0) }
    var issue by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    if (collapsed) return
    val field = fields.getOrNull(page) ?: return
    val key = field.string("key")
    val noteKey = field.string("noteKey")
    val options = fieldOptions(field)
    val multi = field.string("type") == "array"
    val claude = noteKey.endsWith("_custom")
    val title = if (claude) field.string("description").ifEmpty { request.string("message") } else field.string("title")
    val caption = field.string(if (claude) "title" else "description")
    val selected = values[key]
    val last = page == fields.lastIndex
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }

    fun advance() {
        try {
            val result = validateAnswers(if (last) all else listOf(field), values, last)
            issue = null
            focus.clearFocus()
            if (last) client.answer(request, result) else page++
        } catch (e: FormIssue) {
            val i = fields.indexOfFirst { it.string("key") == e.field }
            if (i >= 0) page = i
            issue = e.message
        }
    }

    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val label = listOfNotNull(
                if (fields.size > 1) "${page + 1} of ${fields.size}" else null,
                caption.takeIf { it.isNotBlank() && it != title },
                if (multi) "Select all that apply" else null,
            ).joinToString("  ·  ")
            if (label.isNotBlank()) Text(label, color = cardDetail, fontSize = 13.sp)
        }
        Text(title, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        if (request.flag("asynchronous") && request.string("message").isNotBlank()) {
            Text(request.string("message"), color = Rex.textDim, fontSize = 13.sp)
        }
        for ((i, option) in options.withIndex()) {
            val value = option["value"] ?: continue
            val picked = if (multi) value in (selected as? JsonArray).orEmpty() else selected == value
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .background(if (picked) style.accent.copy(.18f) else Rex.text.copy(.055f))
                    .semantics { this.selected = picked }
                    .clickable(enabled = enabled, role = if (multi) Role.Checkbox else Role.RadioButton) {
                        val next = toggleAnswer(field, selected, value)
                        if (next == null) values.remove(key) else values[key] = next
                        issue = null
                    }.padding(11.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(24.dp).background(if (picked) style.accent else Rex.text.copy(.08f),
                        if (multi) RoundedCornerShape(7.dp) else CircleShape), contentAlignment = Alignment.Center) {
                        if (picked) Icon(Icons.Outlined.Check, "Selected", tint = style.onAccent, modifier = Modifier.size(15.dp))
                            else Text("${i + 1}", fontSize = 12.sp, color = cardDetail)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(option.string("title"), color = Rex.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (option.string("description").isNotEmpty() && (picked || style.get("questionStyle") != "compact")) Text(option.string("description"),
                            color = cardDetail, fontSize = 13.sp)
                    }
                }
                val preview = option.string("preview")
                if (picked && preview.isNotBlank() && style.enabled("questionPreviews")) {
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().panel(12.dp).padding(10.dp)) {
                        Markdown(preview)
                    }
                }
            }
        }
        if (noteKey.isNotEmpty() || options.isEmpty()) {
            val answerKey = noteKey.ifEmpty { key }
            val text = (values[answerKey] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val hint = if (noteKey.isNotEmpty()) "Type an answer or add a note…" else "Your answer…"
            val keyboard = when (field.string("type")) {
                "integer" -> KeyboardType.Number
                "number" -> KeyboardType.Decimal
                else -> KeyboardType.Text
            }
            key(answerKey) {
                BasicTextField(
                    text, {
                        if (it.isBlank()) values.remove(answerKey) else values[answerKey] = JsonPrimitive(it)
                        issue = null
                    },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Rex.bg.copy(.45f))
                        .semantics { contentDescription = hint }.padding(13.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard), maxLines = 4,
                    textStyle = TextStyle(fontSize = 15.sp, color = Rex.text), cursorBrush = SolidColor(style.accent),
                    decorationBox = { input -> Box { if (text.isEmpty()) Text(hint, fontSize = 14.sp, color = Rex.textDim); input() } },
                )
            }
        }
    }
    issue?.let { Text(it, color = Rex.palette.readable(Rex.blocked), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { focus.clearFocus(); client.answer(request, null) }, enabled = enabled) { Text("Skip", color = Rex.textDim) }
        Spacer(Modifier.weight(1f))
        if (page > 0) TextButton(onClick = { issue = null; page-- }) { Text("Back", color = Rex.text) }
        Primary(if (!last) "Next" else if (fields.size > 1) "Send answers" else "Send answer", enabled = enabled) { advance() }
    }
}
