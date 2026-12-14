package com.jeffarese.rexmobile.ui.acp

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.ui.Rex
import kotlinx.coroutines.delay
import java.net.URI

internal data class Destination(val uri: String, val name: String, val host: String)

internal fun destination(value: String, label: String = ""): Destination? {
    if (value.length > 4096 || value.any {
        it.isWhitespace() || it == '\\' || it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
    }) return null
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in listOf("https", "http") || uri.userInfo != null || uri.port > 65535) return null
    val host = uri.host?.lowercase() ?: return null
    val authority = if (uri.port < 0) host else "$host:${uri.port}"
    return Destination(value, label.trim().ifEmpty { authority }, authority)
}

internal fun imagePath(uri: String): Boolean = uri.length in 1..4096 && '\u0000' !in uri &&
    ("://" !in uri || uri.startsWith("file://")) &&
    uri.substringAfterLast('.', "").lowercase() in listOf("png", "jpg", "jpeg", "webp", "gif")

internal data class Block(val type: String, val text: String, val info: String = "")

private val heading = Regex("""^(#{1,6})\s+(.+)$""")
private val bullet = Regex("""^(\s*)[-+*]\s+""")
private val fence = Regex("""^\s*(`{3,}|~{3,})(.*)$""")
private val dividerCell = Regex(""":?-+:?""")

internal fun tableCells(line: String): List<String> = buildList {
    val source = line.trim().removePrefix("|")
    val cell = StringBuilder()
    var i = 0
    while (i < source.length) {
        val c = source[i++]
        when {
            c == '\\' && source.getOrNull(i) == '|' -> cell.append(source[i++])
            c == '|' -> { add(cell.toString().trim()); cell.clear() }
            else -> cell.append(c)
        }
    }
    if (cell.isNotEmpty() || !source.endsWith('|')) add(cell.toString().trim())
}

private fun tableDivider(line: String) = '|' in line && '-' in line && tableCells(line).all(dividerCell::matches)

/** Keep fenced code, including an incomplete streaming fence, out of inline link parsing. */
internal fun markdownBlocks(text: String): List<Block> = buildList {
    val lines = text.lines()
    val buffer = mutableListOf<String>()
    fun flush() {
        if (buffer.isNotEmpty()) add(Block("text", buffer.joinToString("\n")))
        buffer.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i++]
        val start = fence.matchEntire(line)
        val header = heading.matchEntire(line)
        when {
            start != null -> {
                flush()
                val delimiter = start.groupValues[1]
                val lang = start.groupValues[2].trim().take(48)
                val code = mutableListOf<String>()
                while (i < lines.size) {
                    val next = lines[i++]
                    if (next.trim().startsWith(delimiter) && next.trim().all { it == delimiter.first() }) break
                    code += next
                }
                add(Block("code", code.joinToString("\n"), lang))
            }
            header != null -> { flush(); add(Block("heading", header.groupValues[2], header.groupValues[1])) }
            line.isBlank() -> flush()
            line.trim() in listOf("---", "***", "___") -> { flush(); add(Block("rule", "")) }
            line.startsWith("> ") -> { flush(); add(Block("quote", line.removePrefix("> "))) }
            '|' in line && i < lines.size && tableDivider(lines[i]) -> {
                flush()
                val divider = lines[i++]
                val rows = mutableListOf(line)
                while (i < lines.size && '|' in lines[i]) rows += lines[i++]
                add(Block("table", rows.joinToString("\n"), divider))
            }
            else -> {
                val prefix = bullet.find(line)
                buffer += if (prefix == null) line else prefix.groupValues[1] + "•  " + line.substring(prefix.value.length)
            }
        }
    }
    flush()
}

internal data class InlinePiece(val kind: String, val label: String, val target: String = "")
private val token = Regex("""`[^`\n]{1,2048}`|!?\[[^\[\]\n]{0,512}\]\(|https?://[^\s<>"'`\]]+|\*\*[^*\n]{1,2048}\*\*|__[^_\n]{1,2048}__|~~[^~\n]{1,2048}~~|\*[^*\n]{1,1024}\*""", RegexOption.IGNORE_CASE)

private fun uriEnd(value: String, start: Int, stop: Int, markdown: Boolean): Int {
    var depth = 0
    for (i in start until stop) {
        val c = value[i]
        if (c == '(') depth++
        if (c == ')' && --depth < 0) return i
        if (c == '\n') break
    }
    return if (markdown) -1 else stop
}

internal fun inlinePieces(text: String): List<InlinePiece> = buildList {
    var start = 0
    var limit = 0
    while (start < text.length && limit++ < 4096) {
        val m = token.find(text, start) ?: break
        if (m.range.first > start) add(InlinePiece("plain", text.substring(start, m.range.first)))
        val value = m.value
        start = m.range.last + 1
        val part = when {
            value.startsWith('`') -> InlinePiece("code", value.drop(1).dropLast(1))
            value.startsWith('[') || value.startsWith("![") -> {
                val end = uriEnd(text, start, minOf(text.length, start + 4097), true)
                if (end < 0) InlinePiece("plain", value) else {
                    val uri = text.substring(start, end).removeSurrounding("<", ">")
                    start = end + 1
                    InlinePiece("link", value.substringAfter('[').dropLast(2).ifBlank { "Image" }, uri)
                }
            }
            value.startsWith("http", true) -> {
                val end = uriEnd(value, 0, value.length, false)
                val uri = value.take(end).trimEnd('.', ',', '!', '?', ':', ';')
                start = m.range.first + uri.length
                InlinePiece("link", uri, uri)
            }
            value.startsWith("**") || value.startsWith("__") -> InlinePiece("strong", value.drop(2).dropLast(2))
            value.startsWith("~~") -> InlinePiece("strike", value.drop(2).dropLast(2))
            else -> InlinePiece("em", value.drop(1).dropLast(1))
        }
        add(part)
    }
    if (start < text.length) add(InlinePiece("plain", text.substring(start)))
}

internal fun proseLinks(text: String): List<Destination> {
    if (!text.contains("http", ignoreCase = true)) return emptyList()
    return markdownBlocks(text.take(64_000)).asSequence().filterNot { it.type == "code" }
        .flatMap { inlinePieces(it.text) }.filter { it.kind == "link" }
        .mapNotNull { destination(it.target, it.label) }.distinctBy { it.uri }.take(4).toList()
}

@Composable
private fun StyledText(block: Block, modifier: Modifier = Modifier, align: TextAlign? = null, header: Boolean = false) {
    val color = style.accent
    val viewer = LocalMedia.current
    val palette = Rex.palette
    val body = remember(block, color, viewer, palette) {
        buildAnnotatedString {
            for ((kind, text, target) in inlinePieces(block.text)) {
                when (kind) {
                    "strong" -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text) }
                    "em" -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text) }
                    "strike" -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(text) }
                    "code" -> withStyle(SpanStyle(fontFamily = Rex.mono, background = palette.text.copy(.09f),
                        fontSize = .91.em, color = color)) { append(text) }
                    "link" -> {
                        val dest = destination(target, text)
                        if (viewer == null || dest == null && !imagePath(target)) append(text)
                        else withLink(LinkAnnotation.Clickable(
                            tag = target, styles = TextLinkStyles(style = SpanStyle(color = color, textDecoration = TextDecoration.Underline)),
                            linkInteractionListener = {
                                if (dest != null) viewer.link = dest
                                else viewer.open(listOf(ChatImage(name = text, uri = target)), 0)
                            },
                        )) { append(text) }
                    }
                    else -> append(text)
                }
            }
        }
    }
    val heading = block.type == "heading"
    val quote = block.type == "quote"
    val size = style.size + if (heading) maxOf(1, 6 - block.info.length * 2) else if (align != null) -2 else 0
    Text(
        body, color = if (quote) Rex.textDim else Rex.text, fontSize = size.sp, lineHeight = 1.46.em,
        fontFamily = if (style.console) Rex.mono else null, fontWeight = if (heading || header) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = align,
        modifier = if (quote) modifier.fillMaxWidth().background(color.copy(.08f), RoundedCornerShape(10.dp)).padding(10.dp)
            else modifier,
    )
}

@Composable
internal fun Markdown(text: String) {
    if (text.isEmpty()) return
    var limit by remember { mutableIntStateOf(30_000) }
    val blocks = remember(text, limit) { markdownBlocks(text.take(limit)) }
    SelectionContainer {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            blocks.forEach { block ->
                when (block.type) {
                    "rule" -> HorizontalDivider(color = Rex.divider)
                    "code" -> CodeBlock(block.text, block.info)
                    "table" -> MarkdownTable(block)
                    else -> StyledText(block)
                }
            }
            if (text.length > limit) Chip("Read more", Icons.Outlined.ExpandMore) { limit += 30_000 }
        }
    }
}

@Composable
private fun MarkdownTable(block: Block) {
    val rows = remember(block.text) { block.text.lineSequence().take(100).map(::tableCells).toList() }
    val alignments = remember(block.info) {
        tableCells(block.info).map {
            when {
                !it.endsWith(':') -> TextAlign.Start
                it.startsWith(':') -> TextAlign.Center
                else -> TextAlign.End
            }
        }
    }
    val columns = (rows.maxOfOrNull { it.size } ?: return).coerceIn(1, 24)
    Layout(modifier = Modifier.fillMaxWidth().panel(12.dp).horizontalScroll(rememberScrollState()), content = {
        Box(Modifier.background(Rex.text.copy(alpha = .07f)))
        rows.forEachIndexed { index, cells ->
            repeat(columns) { col ->
                StyledText(Block("cell", cells.getOrNull(col).orEmpty()), Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    alignments.getOrNull(col) ?: TextAlign.Start, header = index == 0)
            }
        }
    }) { children, constraints ->
        val cells = children.drop(1)
        val preferred = IntArray(columns) { 44.dp.roundToPx() }
        val minimum = IntArray(columns) { 108.dp.roundToPx() }
        cells.forEachIndexed { index, cell ->
            val col = index % columns
            val width = cell.maxIntrinsicWidth(Constraints.Infinity) + 1
            preferred[col] = maxOf(preferred[col], minOf(width, 320.dp.roundToPx()))
            if (index < columns) minimum[col] = maxOf(minimum[col], minOf(width, 200.dp.roundToPx()))
        }
        val widths = columnWidths(preferred, minimum, constraints.minWidth)
        val heights = IntArray(rows.size)
        val placed = cells.mapIndexed { index, cell ->
            cell.measure(Constraints.fixedWidth(widths[index % columns])).also {
                heights[index / columns] = maxOf(heights[index / columns], it.height)
            }
        }
        val width = widths.sum()
        val header = children.first().measure(Constraints.fixed(width, heights.first()))
        layout(width, heights.sum()) {
            header.placeRelative(0, 0)
            var y = 0
            for (r in rows.indices) {
                var x = 0
                for (col in widths.indices) {
                    placed[r * columns + col].placeRelative(x, y)
                    x += widths[col]
                }
                y += heights[r]
            }
        }
    }
}

// Keep short headers and values together. Only columns with space to give
// wrap, then the table scrolls if even those minima exceed the viewport.
internal fun columnWidths(preferred: IntArray, minimum: IntArray, viewport: Int): IntArray {
    val widths = IntArray(preferred.size) { minOf(preferred[it], minimum[it]) }
    var available = (viewport - widths.sum()).coerceAtLeast(0)
    var flexible = preferred.sum() - widths.sum()
    for (col in widths.indices) {
        val room = preferred[col] - widths[col]
        val extra = if (flexible == 0) available / (widths.size - col)
            else (available.toLong() * room / flexible).toInt()
        widths[col] += extra
        available -= extra
        flexible -= room
    }
    return widths
}

@Composable
internal fun CopyAction(text: String, label: String = "Copy message") {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    IconButton(onClick = { clipboard.setText(AnnotatedString(text)); copied = true }, modifier = Modifier.size(36.dp)) {
        Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, if (copied) "Copied" else label,
            tint = if (copied) Rex.done else Rex.textDim, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun CodeBlock(text: String, language: String = "") {
    var expanded by remember { mutableStateOf(false) }
    val preview = remember(text, expanded) {
        if (expanded) text else text.lineSequence().take(36).joinToString("\n").take(8000)
    }
    Column(Modifier.fillMaxWidth().panel(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(language.ifEmpty { "Code" }, color = Rex.textDim, fontFamily = Rex.mono, fontSize = 12.sp,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            CopyAction(text, "Copy code")
        }
        SelectionContainer {
            Text(preview, fontFamily = Rex.mono, fontSize = (style.size - 2).sp, lineHeight = 1.46.em, color = Rex.text,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
        }
        if (text.length > preview.length) TextButton(onClick = { expanded = true }) { Text("Show all", color = style.accent) }
    }
}
