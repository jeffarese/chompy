package com.jeffarese.rexmobile.ui.acp

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.string
import com.jeffarese.rexmobile.ui.ProgramIcon
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.glyphName
import kotlinx.serialization.json.JsonObject

private val colors = mapOf(
    "violet" to (0xFFC1ADFF to 0xFF7040BD), "blue" to (0xFF8ABFFF to 0xFF175DB5),
    "rose" to (0xFFFF99BE to 0xFFB22A63), "amber" to (0xFFFFC28A to 0xFF9D510C),
    "teal" to (0xFF64DACA to 0xFF007267),
)

/** Herdr preferences supply defaults. Mobile overrides never rewrite the desktop profile. */
@Stable
internal class ChatStyle(private val prefs: SharedPreferences? = null) {
    var defaults by mutableStateOf(JsonObject(emptyMap()))
    var agentAccent by mutableStateOf("")
    private val overrides = mutableStateMapOf<String, String>().apply {
        prefs?.all?.forEach { (key, value) ->
            if (key.startsWith("acp.") && value is String) put(key.removePrefix("acp."), value)
        }
    }
    fun get(key: String, fallback: String = "") = overrides[key]
        ?: defaults.string(key).ifBlank { fallback }
    fun set(key: String, value: String) {
        overrides[key] = value
        prefs?.edit()?.putString("acp.$key", value)?.apply()
    }
    fun reset() {
        val edit = prefs?.edit()
        overrides.keys.forEach { edit?.remove("acp.$it") }
        edit?.apply()
        overrides.clear()
    }
    val customized get() = overrides.isNotEmpty()
    fun enabled(key: String) = get(key) != "false"
    val accent: Color get() {
        val key = get("accent")
        val pair = colors[key] ?: colors.getValue("violet")
        val selected = if (key == "agent" && agentAccent.matches(Regex("#[0-9a-fA-F]{6}"))) {
            Color(android.graphics.Color.parseColor(agentAccent))
        } else Color(if (Rex.palette.dark) pair.first else pair.second)
        return Rex.palette.readable(selected)
    }
    val onAccent get() = if (accent.luminance() > .179f) Color(0xFF15131F) else Color.White
    val size get() = get("textSize").toIntOrNull()?.coerceIn(13, 21) ?: 16
    val gap get() = when (get("spacing")) { "compact" -> 6.dp; "airy" -> 18.dp; else -> 12.dp }
    val console get() = get("chatStyle") == "console"
    val animate get() = get("motion", "full") == "full"
}

internal val LocalChatStyle = staticCompositionLocalOf { ChatStyle() }
internal val style: ChatStyle @Composable get() = LocalChatStyle.current

// Cards lift the background further than the terminal palette's standard
// surface, especially behind selected answers.
internal val cardDetail: Color get() = lerp(Rex.textDim, Rex.text, if (Rex.palette.dark) .30f else .24f)

@Composable
internal fun Modifier.panel(radius: Dp = 18.dp, tint: Color = Color.Transparent, raised: Boolean = false): Modifier {
    val base = if (raised) Rex.surfaceHigh else Rex.surface
    val fill = if (tint == Color.Transparent) base else lerp(base, tint, if (Rex.palette.dark) .09f else .07f)
    val shape = RoundedCornerShape(radius)
    return if (style.get("surface") == "solid") clip(shape).background(fill) else {
        val top = lerp(fill, Rex.text, if (Rex.palette.dark) .045f else .02f)
        clip(shape).background(Brush.verticalGradient(listOf(top, fill.copy(alpha = .94f))))
    }
}

@Composable
internal fun AgentIcon(id: String, size: Dp = 22.dp) {
    if (glyphName(id) != null) ProgramIcon(id, size) else {
        Box(Modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(style.accent.copy(alpha = .12f)), Alignment.Center) {
            Icon(Icons.Outlined.SmartToy, null, tint = style.accent, modifier = Modifier.size(size * .72f))
        }
    }
}

@Composable
internal fun ActionIcon(
    icon: ImageVector, label: String, enabled: Boolean = true, color: Color = Rex.textDim, onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(icon, label, tint = color.copy(alpha = if (enabled) 1f else .36f), modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun Chip(
    text: String, icon: ImageVector? = null, active: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = when { !enabled -> Rex.textFaint; active -> style.accent; else -> Rex.textDim }
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) style.accent.copy(alpha = .14f) else Rex.surfaceHigh.copy(alpha = .65f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Primary(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit,
) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(17.dp), contentPadding = PaddingValues(horizontal = 17.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = style.accent, contentColor = style.onAccent),
    ) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
internal fun SearchInput(value: String, hint: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Rex.text.copy(alpha = .055f))
            .heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = Rex.textDim, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value, onChange, singleLine = true,
            modifier = Modifier.weight(1f).semantics { contentDescription = hint }.padding(vertical = 12.dp),
            textStyle = TextStyle(color = Rex.text, fontSize = 15.sp), cursorBrush = SolidColor(style.accent),
            decorationBox = { input ->
                Box { if (value.isEmpty()) Text(hint, fontSize = 15.sp, color = Rex.textDim, maxLines = 1); input() }
            },
        )
        if (value.isNotEmpty()) ActionIcon(Icons.Outlined.Close, "Clear search") { onChange("") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSheet(title: String, onDismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Rex.surface, contentColor = Rex.text,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { Box(Modifier.padding(top = 9.dp).size(34.dp, 4.dp).clip(CircleShape).background(Rex.divider)) },
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Text(title, color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp,
                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                ActionIcon(Icons.Outlined.Close, "Close") { onDismiss() }
            }
            body()
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
internal fun Label(title: String) {
    Text(title, color = Rex.textDim, fontWeight = FontWeight.Medium, fontSize = 13.sp,
        modifier = Modifier.padding(start = 3.dp, top = 14.dp, bottom = 7.dp))
}

@Composable
internal fun ChatSettings(onDismiss: () -> Unit) {
    val s = style
    var query by remember { mutableStateOf("") }
    val choices = listOf(
        Triple("Transcript", "chatStyle", listOf("reader" to "Reader", "spine" to "Timeline", "console" to "Console")),
        Triple("Text size", "textSize", listOf("16" to "Regular", "14" to "Small", "18" to "Large", "20" to "Larger")),
        Triple("Message spacing", "spacing", listOf("normal" to "Regular", "compact" to "Compact", "airy" to "Airy")),
        Triple("Surfaces", "surface", listOf("glass" to "Glass", "solid" to "Solid")),
        Triple("File edits", "editsView", listOf("inline" to "Inline", "split" to "Side by side")),
        Triple("Welcome illustration", "splashStyle", listOf("ribbon" to "Ribbon", "braille" to "Braille", "glyphs" to "Glyphs", "off" to "Off")),
        Triple("Questions", "questionStyle", listOf("detailed" to "Detailed", "compact" to "Compact")),
        Triple("Motion", "motion", listOf("full" to "Full", "reduced" to "Reduced", "off" to "Off")),
    )
    val toggles = listOf(
        "foldWork" to "Group work steps", "foldThinking" to "Fold thinking", "autoScroll" to "Follow new replies",
        "showTimings" to "Show timings", "showImages" to "Image thumbnails", "showLinks" to "Link cards",
        "questionPreviews" to "Answer previews",
    )
    val terms = query.trim().split(" ")
    fun matches(name: String) = terms.all { name.contains(it, true) }
    ChatSheet("Chat settings", onDismiss) {
        SearchInput(query, "Search settings") { query = it }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (matches("Accent color Iris Ocean Rose Amber Lagoon Agent")) {
                Label("Accent color")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { (key, pair) ->
                        val color = Color(if (Rex.palette.dark) pair.first else pair.second)
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).clickable(onClickLabel = "Use $key") { s.set("accent", key) }
                                .semantics { contentDescription = "$key accent" }.padding(5.dp).background(color, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (s.get("accent", "auto").let { if (it == "auto") "violet" else it } == key) {
                                Icon(Icons.Outlined.Check, null, tint = s.onAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Chip("Agent", active = s.get("accent") == "agent") { s.set("accent", "agent") }
                }
            }
            choices.filter { matches(it.first + " " + it.third.joinToString(" ") { v -> v.second }) }.forEach { (label, key, values) ->
                Label(label)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    values.forEach { (id, name) ->
                        Chip(name, active = s.get(key, values.first().first) == id) { s.set(key, id) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            toggles.filter { matches(it.second) }.forEach { (key, label) ->
                val enabled = s.enabled(key)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Switch) { s.set(key, (!enabled).toString()) }.heightIn(min = 50.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, fontSize = 15.sp, color = Rex.text, modifier = Modifier.weight(1f))
                    Switch(enabled, onCheckedChange = null, colors = SwitchDefaults.colors(
                        checkedTrackColor = s.accent, checkedThumbColor = s.onAccent,
                    ))
                }
            }
            if (s.customized && matches("Reset to Herdr defaults")) {
                TextButton(onClick = s::reset) { Text("Use Herdr defaults", color = s.accent) }
            }
            Text("Applies to chats on this device. Herdr’s settings stay as they are.", fontSize = 13.sp, color = Rex.textDim,
                modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}
