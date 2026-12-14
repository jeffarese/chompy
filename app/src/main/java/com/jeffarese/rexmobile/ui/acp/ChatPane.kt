package com.jeffarese.rexmobile.ui.acp

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.prettyPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.*

@Composable
internal fun ChatPane(
    client: AcpClient, chat: Conversation, warning: String?,
    onRetry: () -> Unit, onNew: () -> Unit, onSwitch: (String?) -> Unit, onSettings: () -> Unit,
    onHistory: () -> Unit = {},
) {
    val session = client.paneSession
    val isNew = session?.items.isNullOrEmpty() && (chat.warmup || chat.acpId.isBlank() && !chat.live)
    val empty = chat.machine.isEmpty() && session?.items.isNullOrEmpty() && (isNew || session != null && !session.meta.flag("resumed"))
    val agent = client.directory?.agent(chat.agent)
    val label = listOfNotNull(agent?.name ?: chat.agent, chat.machine.ifEmpty { null }).joinToString(" · ")
    val path = prettyPath(chat.cwd).orEmpty().ifEmpty { "~" }
    val request = session?.request
    var collapsed by remember(chat.id, request?.string("requestId")) { mutableStateOf(false) }
    var slow by remember(chat.id, client.opening) { mutableStateOf(false) }
    LaunchedEffect(chat.id, client.opening) {
        if (client.opening) { delay(6000); slow = true }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionIcon(Icons.AutoMirrored.Outlined.ArrowBack, "All chats", color = Rex.text, onClick = client::leave)
            Row(
                Modifier.weight(1f).clip(CircleShape).clickable(
                    enabled = empty && client.connected && client.pending == null, onClickLabel = "Choose agent and folder",
                    role = Role.Button, onClick = { onSwitch(null) },
                ).padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                AgentIcon(chat.agent, 28.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (empty) Icon(Icons.Outlined.ExpandMore, null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
                    }
                    val status = when {
                        !client.connected -> "Reconnecting…"
                        client.closed -> "Disconnected"
                        client.opening && slow -> "Still connecting…"
                        client.opening -> "Starting…"
                        session?.permission != null -> "Approval needed"
                        session?.question != null -> "Needs your input"
                        session?.status == "cancelling" -> "Stopping…"
                        session?.busy == true -> session.meta.string("activity").ifBlank { "Working…" }
                        else -> path
                    }
                    Text(status, fontSize = 12.sp, maxLines = 1, color = if (request != null) style.accent else Rex.textDim,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            if (session?.busy == true || client.opening || !client.connected && warning == null) {
                CircularProgressIndicator(Modifier.padding(6.dp).size(15.dp), strokeWidth = 1.8.dp, color = style.accent)
            } else if (session != null) {
                Usage(session)
            }
            ActionIcon(Icons.Outlined.Add, "New chat", client.connected && client.pending == null, onClick = onNew)
            ActionIcon(Icons.Outlined.Tune, "Chat settings", onClick = onSettings)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxHeight < 420.dp
            val requestHeight = maxHeight * if (compact) .89f else .65f
            val showWelcome = empty && request == null
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (showWelcome) {
                    // Only the space above the editor absorbs the IME animation.
                    // Keep the agent row and the focused draft mounted throughout.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val artHeight = (maxHeight - 144.dp).coerceIn(0.dp, 108.dp)
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (artHeight > 0.dp && style.get("splashStyle") != "off") {
                                WelcomeArt(Modifier.widthIn(max = 320.dp).fillMaxWidth(.83f).height(artHeight))
                            }
                            val workspace = path.trimEnd('/').substringAfterLast('/')
                            Text(
                                if (workspace == "~" || workspace.isBlank()) "What’s next?" else "What’s next in $workspace?",
                                color = Rex.text, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 21.sp,
                                fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 18.dp),
                            )
                            WelcomeAgents(client, chat, onSwitch)
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (session != null) key(session.id) { Transcript(client, session, label) }
                    }
                }
                val issue = warning ?: client.notice ?: session?.meta?.string("queueError")?.ifBlank { null }
                    ?: session?.meta?.string("error")?.ifBlank { null }
                    ?: if (slow && client.opening) "Waiting for $label to start." else null
                if (issue != null) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().panel(15.dp, Rex.blocked)
                        .padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(issue, color = Rex.text, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(vertical = 9.dp))
                        when {
                            warning != null -> TextButton(onClick = onRetry) { Text("Retry", color = style.accent) }
                            chat.mirrored && (client.closed || slow && client.opening) ->
                                TextButton(onClick = { client.leave() }) { Text("All chats", color = style.accent) }
                            client.closed || slow && client.opening -> TextButton(onClick = {
                                if (client.opening) client.leave()
                                client.open(chat.copy(live = false))
                            }) { Text(if (chat.acpId.isNotBlank()) "Resume" else "Retry", color = style.accent) }
                            client.notice != null -> ActionIcon(Icons.Outlined.Close, "Dismiss") { client.notice = null }
                        }
                    }
                }
                if (request != null) {
                    key(chat.id, request.string("requestId")) {
                        RequestCard(client, session, request, requestHeight, collapsed) { collapsed = !collapsed }
                    }
                }
                if (request == null || !compact || collapsed) {
                    key(chat.id) {
                        Composer(client, compact || showWelcome, request != null, { onSwitch(null) }, onHistory, onSettings, onNew,
                            onDraftFocus = { if (request != null) collapsed = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun Usage(session: AcpSession) {
    val usage = session.meta.obj("usage") ?: return
    val total = usage.number("size") ?: return
    val used = usage.number("used") ?: return
    if (total <= 0) return
    val percent = (100.0 * used / total).roundToInt().coerceIn(0, 100)
    var details by remember { mutableStateOf(false) }
    val cost = usage.obj("cost")
    val amount = cost?.string("amount")?.toDoubleOrNull()
    val price = if (amount == null) null else String.format(Locale.US, "%.2f %s", amount, cost.string("currency"))
    Column(
        Modifier.clip(CircleShape).clickable(onClickLabel = "Context usage") { details = true }.padding(9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$percent%", color = Rex.textDim, fontSize = 11.sp)
        Box(Modifier.padding(top = 3.dp).size(27.dp, 3.dp).background(Rex.divider, CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(percent / 100f).background(style.accent, CircleShape))
        }
    }
    if (details) ChatSheet("Context usage", { details = false }) {
        Text("$used of $total tokens  ·  $percent%", color = Rex.text)
        if (price != null) Text(price, color = Rex.textDim, fontSize = 14.sp)
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun WelcomeAgents(client: AcpClient, chat: Conversation, onSwitch: (String?) -> Unit) {
    val agents = client.directory?.agents.orEmpty()
    if (agents.isEmpty()) return
    Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (agent in agents) {
            val selected = agent.id == chat.agent
            Row(
                Modifier.clip(CircleShape).background(if (selected) style.accent.copy(.14f) else Color.Transparent)
                    .clickable(enabled = client.connected && client.pending == null, role = Role.Button) {
                        if (selected || agent.lazy) onSwitch(agent.id) else {
                            client.open(Conversation.new(agent.id, chat.cwd), moveDraft = true)
                        }
                    }.padding(horizontal = 11.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AgentIcon(agent.id, 18.dp)
                Text(agent.name, color = if (selected) Rex.text else Rex.textDim, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** The six rows of each frame come from Herdr's sky-frames.js in display
 * order. Draw Braille as dots so it works even on devices missing the font. */
@Composable
internal fun WelcomeArt(modifier: Modifier) {
    val medium = style.get("splashStyle")
    if (medium !in listOf("glyphs", "braille")) {
        if (medium != "off") Ribbon(modifier)
        return
    }
    val context = LocalContext.current
    var frames by remember(medium) { mutableStateOf<List<List<String>>>(emptyList()) }
    LaunchedEffect(medium) {
        frames = withContext(Dispatchers.IO) {
            context.assets.open("acp-$medium.txt").bufferedReader().use { it.readLines().chunked(6) }
        }
    }
    val phase = if (style.animate) {
        rememberInfiniteTransition(label = "Sky").animateFloat(0f, 64f,
            animationSpec = infiniteRepeatable(tween(64 * 33, easing = LinearEasing)), label = "Sky frame")
    } else remember { mutableFloatStateOf(0f) }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.MONOSPACE
    } }
    val order = remember { intArrayOf(0, 3, 1, 4, 2, 5, 6, 7) }
    val accent = style.accent
    val horizon = Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(.55f), Color.Transparent))
    val sky = if (Rex.palette.dark) Color(0xFF81BBFF) else Color(0xFF4588D9)
    Canvas(modifier) {
        val rows = frames.getOrNull(phase.value.toInt() % 64) ?: return@Canvas
        val dx = min(size.width / 124f, size.height / 26f)
        val left = (size.width - 124 * dx) / 2f
        val top = size.height / 2f - 12 * dx
        if (dx <= 0f) return@Canvas
        paint.textSize = 3.3f * dx
        rows.forEachIndexed { i, row ->
            val color = androidx.compose.ui.graphics.lerp(accent, sky, i / 5f).copy(alpha = .56f + .07f * i)
            val y = top + i * 4f * dx
            if (medium == "glyphs") {
                paint.color = color.toArgb()
                drawContext.canvas.nativeCanvas.drawText(row, left, y + 3f * dx, paint)
            } else {
                row.forEachIndexed { col, c ->
                    val bits = c.code - 0x2800
                    if (bits != 0) for (k in order.indices) {
                        if (bits and (1 shl order[k]) != 0) drawCircle(color, dx * .37f,
                            Offset(left + (2 * col + k % 2 + .5f) * dx, y + (k / 2 + .5f) * dx))
                    }
                }
            }
        }
        val base = top + 24f * dx
        drawLine(horizon, Offset(left, base), Offset(size.width - left, base), 1.dp.toPx())
    }
}

/** Draw the desktop welcome motif at the device's resolution, in the chosen accent. */
@Composable
internal fun Ribbon(modifier: Modifier = Modifier) {
    val phase = if (style.animate) {
        rememberInfiniteTransition(label = "Ribbon").animateFloat(
            initialValue = 0f, targetValue = 2f * PI.toFloat(),
            animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing)), label = "Ribbon phase",
        )
    } else remember { mutableFloatStateOf(.45f) }
    val accent = style.accent
    val sky = if (Rex.palette.dark) Color(0xFF81BBFF) else Color(0xFF4588D9)
    val mint = if (Rex.palette.dark) Color(0xFF7FDBDC) else Color(0xFF189A99)
    val line = remember { Path() }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w == 0f || h == 0f) return@Canvas
        val t = phase.value
        for (i in 0..2) {
            drawCircle(
                Brush.radialGradient(listOf(listOf(accent, sky, mint)[i].copy(.11f), Color.Transparent),
                    center = Offset(w * (.25f + i * .24f), h * .53f), radius = h * .50f),
                radius = h * .5f, center = Offset(w * (.25f + i * .24f), h * .53f),
            )
        }
        val brush = Brush.horizontalGradient(listOf(accent.copy(.08f), accent.copy(.8f), sky, mint.copy(.65f), mint.copy(.04f)))
        for (i in 0..2) {
            fun y(x: Float, underneath: Boolean): Float {
                val window = sin(x * PI).toFloat().coerceAtLeast(0f)
                val center = .5f + .065f * cos(t + i * 1.4f)
                val wave = sin(8.7f * x - 8.7f * center + i * 2.15f + .48f * sin(t + i))
                val lift = .52f + (i - 1) * .046f
                val width = if (underneath) .105f * window * (.51f + .49f * cos(15f * x + i + t)) else 0f
                return h * (lift + window * wave * (.14f + i * .035f) + width)
            }
            line.reset()
            line.moveTo(0f, y(0f, false))
            for (p in 1..96) {
                val x = p / 96f
                line.lineTo(x * w, y(x, false))
            }
            drawPath(line, brush, style = Stroke(width = 1.2.dp.toPx()), alpha = .78f)
            for (p in 96 downTo 0) {
                val x = p / 96f
                line.lineTo(x * w, y(x, true))
            }
            line.close()
            drawPath(line, brush, alpha = .52f)
        }
    }
}
