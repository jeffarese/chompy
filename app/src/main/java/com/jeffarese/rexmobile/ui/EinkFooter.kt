package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.RemoteTerminal

/**
 * Folded bottom input bar, matching [CollapsedHeader] at the top of the terminal:
 * takes just one thin 28dp row and unfolds with a single tap anywhere on it.
 */
@Composable
internal fun CollapsedFooter(
    draft: String,
    working: Boolean,
    onExpand: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(Rex.surface)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = Rex.divider)
        Row(
            Modifier
                .fillMaxWidth()
                .reachingTap(drawn = 28.dp, onClickLabel = "展開底部輸入欄", onClick = onExpand)
                .padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val label = when {
                draft.isNotBlank() -> "草稿：${draft.replace('\n', ' ').trim()}"
                working -> "執行中… · 點此展開輸入欄"
                else -> "點此展開輸入欄"
            }
            Text(
                label,
                color = if (draft.isNotBlank()) Rex.text else Rex.textDim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.ExpandLess, "展開底部輸入欄", tint = Rex.textDim, modifier = Modifier.size(18.dp))
        }
    }
}

/** Slim top handle above the expanded InputPanel for one-tap folding. */
@Composable
internal fun FooterCollapseHandle(onCollapse: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "收起底部輸入欄", onClick = onCollapse)
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(999.dp)).background(Rex.divider))
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Outlined.ExpandMore, "收起底部輸入欄", tint = Rex.textDim, modifier = Modifier.size(16.dp))
        }
    }
}

private val BOX_BORDER = Regex("""^[\s─━═╭╮╰╯┌┐└┘┬┴┼│┃┄┅┈┉-]+$""")
private val CLI_STATUS_HINTS = listOf(
    "ask codex", "context left", "% left", "? for shortcuts",
    "bypass permissions", "accept edits", "plan mode", "shift+tab",
    "type your message", "ask anything", "gemini", "claude", "gpt-", "o3", "o4",
)

/**
 * Estimate how many bottom rows of [terminal] belong to the AI CLI's own input box + model/usage footer
 * (e.g., Codex's "› Ask Codex to do anything" + "gpt-... · 84% left", Claude Code's "❯" box + mode/effort,
 * or Antigravity CLI's bottom composer + model bar). Returns 0 for plain shells or when no CLI footer is seen.
 */
internal fun detectCliFooterRows(terminal: RemoteTerminal?, isAgentPane: Boolean): Int {
    val emu = terminal?.session?.emulator ?: return 0
    val totalRows = emu.mRows
    if (totalRows < 12) return 0
    val scanCount = minOf(10, totalRows)
    val startRow = totalRows - scanCount
    val screen = emu.screen
    val lines = List(scanCount) { i ->
        val r = startRow + i
        screen.getSelectedText(0, r, emu.mColumns, r, true, false).orEmpty().trimEnd()
    }

    // Find the last non-blank row near the bottom.
    var bottomIdx = lines.indexOfLast { it.isNotBlank() }
    if (bottomIdx < 0) return 0

    // Look for recognizable CLI prompt/status cues in the bottom scan window.
    var promptIdx = -1
    var hasStatusCue = false
    for (i in bottomIdx downTo 0) {
        val raw = lines[i]
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        if (CLI_STATUS_HINTS.any { it in lower }) hasStatusCue = true
        val looksLikePrompt = trimmed.startsWith("›") || trimmed.startsWith("❯") ||
            lower.contains("ask codex") || lower.contains("type your message") ||
            trimmed.startsWith("│ ›") || trimmed.startsWith("│ ❯") || trimmed.startsWith("│ >")
        if (looksLikePrompt) {
            promptIdx = i
            break
        }
    }

    if (promptIdx >= 0 && (hasStatusCue || isAgentPane)) {
        var topIdx = promptIdx
        // Include up to 2 border / blank separator lines right above the prompt box.
        var above = topIdx - 1
        var steps = 0
        while (above >= 0 && steps < 2) {
            val t = lines[above].trim()
            if (t.isEmpty() || BOX_BORDER.matches(t)) {
                topIdx = above
                above--
                steps++
            } else {
                break
            }
        }
        return (scanCount - topIdx).coerceIn(3, 7)
    }

    // Fallback: if this is definitely an active agent pane (Codex / Claude / agy) with a visible status bar,
    // fold a conservative 4 rows so model/usage + prompt box tuck cleanly out of sight.
    return if (isAgentPane && hasStatusCue) 4 else 0
}

