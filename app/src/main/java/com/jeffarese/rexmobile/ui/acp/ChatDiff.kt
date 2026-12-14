package com.jeffarese.rexmobile.ui.acp

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.ui.Rex
import kotlinx.serialization.json.JsonObject

internal data class SplitLine(val old: JsonObject?, val new: JsonObject?)

/** Pair adjacent deletions and insertions without losing the adapter's original line numbers. */
internal fun splitLines(lines: List<JsonObject>): List<SplitLine> = buildList {
    var i = 0
    while (i < lines.size) {
        if (lines[i].string("kind") !in listOf("add", "del")) {
            add(SplitLine(lines[i], lines[i]))
            i++
            continue
        }
        val deleted = mutableListOf<JsonObject>()
        val added = mutableListOf<JsonObject>()
        while (i < lines.size && lines[i].string("kind") == "del") deleted += lines[i++]
        while (i < lines.size && lines[i].string("kind") == "add") added += lines[i++]
        repeat(maxOf(deleted.size, added.size)) { add(SplitLine(deleted.getOrNull(it), added.getOrNull(it))) }
    }
}

@Composable
internal fun DiffCounts(stats: JsonObject) {
    Text("+${stats.number("added") ?: 0}", fontSize = 12.sp, fontFamily = Rex.mono, color = Rex.palette.readable(Rex.done))
    Text("−${stats.number("removed") ?: 0}", fontSize = 12.sp, fontFamily = Rex.mono, color = Rex.palette.readable(Rex.error))
}

@Composable
internal fun DiffView(diff: JsonObject) {
    val preference = style.get("editsView")
    var split by remember(preference) { mutableStateOf(preference == "split") }
    val lines = remember(diff) { diff.rows("lines") }
    var page by remember(diff) { mutableIntStateOf(0) }
    val size = 72
    val shown = lines.drop(page * size).take(size)
    Column(Modifier.fillMaxWidth().panel(13.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 11.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val path = diff.string("path")
            Text(path.substringAfterLast('/').ifBlank { "File edit" }, fontSize = 13.sp, fontFamily = Rex.mono,
                color = Rex.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            DiffCounts(diff)
            ActionIcon(if (split) Icons.Outlined.ViewStream else Icons.Outlined.Compare,
                if (split) "Inline diff" else "Side by side diff", color = style.accent) { split = !split }
        }
        SelectionContainer {
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max)) {
                if (split) {
                    for ((old, new) in splitLines(shown)) {
                        Row(Modifier.fillMaxWidth()) {
                            DiffText(old, "oldLn", Modifier.weight(1f).widthIn(min = 220.dp))
                            DiffText(new, "newLn", Modifier.weight(1f).widthIn(min = 220.dp))
                        }
                    }
                } else {
                    for (line in shown) DiffText(line, null, Modifier.fillMaxWidth())
                }
            }
        }
        if (lines.size > size) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(enabled = page > 0, onClick = { page-- }) { Text("Previous", color = if (page > 0) style.accent else Rex.textFaint) }
                Text("${page + 1} of ${(lines.size + size - 1) / size}", fontSize = 12.sp, color = Rex.textDim)
                val more = (page + 1) * size < lines.size
                TextButton(enabled = more, onClick = { page++ }) { Text("Next", color = if (more) style.accent else Rex.textFaint) }
            }
        }
        if (diff.flag("truncated")) Text("Large edit. Open the full file on the host.", fontSize = 12.sp, color = Rex.textDim,
            modifier = Modifier.padding(10.dp))
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun DiffText(line: JsonObject?, side: String?, modifier: Modifier) {
    val kind = line?.string("kind")
    val color = when (kind) { "add" -> Rex.done; "del" -> Rex.error; else -> null }
    val sign = when (kind) { "add" -> "+"; "del" -> "−"; else -> " " }
    val numbers = when {
        line == null -> ""
        side == null -> line.string("oldLn").padStart(3) + " " + line.string("newLn").padStart(3)
        else -> line.string(side).padStart(3)
    }
    Row(modifier.background(color?.copy(.105f) ?: Color.Transparent).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text("$numbers ", fontFamily = Rex.mono, fontSize = 12.sp, color = Rex.textDim)
        Text("$sign ", fontFamily = Rex.mono, fontSize = 12.sp, color = color?.let { Rex.palette.readable(it) } ?: Rex.textDim)
        Text(line?.string("text").orEmpty(), fontFamily = Rex.mono, fontSize = 12.sp, color = Rex.text, softWrap = false)
    }
}
