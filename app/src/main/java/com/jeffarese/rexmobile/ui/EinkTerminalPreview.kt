package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.rex.RemoteFiles
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlinx.coroutines.withTimeoutOrNull

// A terminal snapshot can contain just the filename. Claim that tap synchronously,
// before TerminalView sends mouse-down to the remote program. Resolve it afterwards.
internal data class MediaTap(val text: String, val index: Int, val underlined: Boolean = false) {
    private fun hits(range: IntRange) = index in range

    fun containsLabel(label: String): Boolean {
        if (label.length < 2) return false
        val start = text.lastIndexOf(label, index)
        if (start < 0 || index >= start + label.length) return false
        // Don't resolve "film.mp4" inside "other-film.mp4" or "film.mp4.bak".
        return (start == 0 || !isNamePart(text[start - 1])) &&
            (start + label.length == text.length || !isNamePart(text[start + label.length]))
    }

    fun candidates(items: List<RecentMediaItem>): List<RecentMediaItem> {
        val matches = items.filter { containsLabel(it.name) }.distinctBy { it.id }
        val longest = matches.maxOfOrNull { it.name.length } ?: return emptyList()
        return matches.filter { it.name.length == longest }
    }

    fun visibleUrl() = PREVIEW_URL_IN_LINE.findAll(text).firstOrNull { hits(it.range) }?.value
    fun path() = MEDIA_PATH_REGEX.findAll(text).firstOrNull { hits(it.range) }?.value
    fun looksLikeFile(): Boolean = FILE.findAll(text).any { hits(it.range) }

    private companion object {
        fun isNamePart(c: Char) = c.isLetterOrDigit() || c in "._-"
        // Allow spaces in a standalone label. Stop at another file extension,
        // terminal borders, markup or path separators.
        val FILE = Regex(
            """[^\s/\\<>"'\x60\[\]()│]+(?: [^\s/\\<>"'\x60\[\]()│]+){0,5}?\.(?:png|jpe?g|webp|gif|bmp|mp4|mov|webm|mkv|mp3|wav|m4a|aac|ogg|flac|html?)(?![\w.])""",
            RegexOption.IGNORE_CASE,
        )
    }
}

internal fun readTap(emu: TerminalEmulator?, col: Int, row: Int, line: String): MediaTap {
    if (emu == null) return MediaTap(line, col)
    val screen = emu.screen
    if (row !in -screen.activeTranscriptRows until emu.mRows || col !in 0 until emu.mColumns) {
        return MediaTap(line, col)
    }
    // Ghostty knows the true column boundaries, including CJK, emoji and combining marks.
    val cells = screen.allocateFullLineIfNecessary(row)
    val offset = cells.findStartOfColumn(if (col > 0 && cells.getWidth(col) == 0) col - 1 else col)
    var first = row
    var last = row
    while (first > maxOf(-screen.activeTranscriptRows, row - 6) && screen.getLineWrap(first - 1)) first--
    while (last < minOf(emu.mRows - 1, row + 6) && screen.getLineWrap(last)) last++
    fun rows(start: Int, end: Int) = screen.getSelectedText(0, start, emu.mColumns, end, true, false)
    val before = if (first < row) rows(first, row - 1) else ""
    val effect = TextStyle.decodeEffect(screen.getStyleAt(row, col))
    return MediaTap(before + rows(row, last), before.length + offset, TextStyle.decodeUnderlineStyle(effect) != 0)
}

internal fun MediaTap.links(osc: List<Pair<String, String>>, host: String?): List<PreviewTarget.RemoteUrl> {
    visibleUrl()?.let { return listOf(PreviewTarget.RemoteUrl(it, rewriteLocalPreviewUrl(it, host))) }
    return osc.filter { (label, url) ->
        containsLabel(label) && (PREVIEW_URL_IN_LINE.matches(url) ||
            ((url.startsWith("http://") || url.startsWith("https://")) && looksLikeMediaUrl(url)))
    }.map { (label, url) -> PreviewTarget.RemoteUrl(url, rewriteLocalPreviewUrl(url, host), label) }
        .distinctBy { it.resolvedUrl }
}

internal fun MediaTap.intercept(
    osc: List<Pair<String, String>>,
    host: String?,
    isCodex: Boolean,
    open: (PreviewTarget) -> Unit,
    lookup: () -> Unit,
): Boolean {
    val links = links(osc, host)
    val path = path()
    when {
        fileHints(osc).isNotEmpty() -> lookup()
        links.size == 1 -> open(links.single())
        path != null -> open(PreviewTarget.RemotePath(path))
        links.isNotEmpty() || looksLikeFile() -> lookup()
        // A known ordinary web link or source file keeps the terminal's normal behavior.
        osc.any { (label, _) -> containsLabel(label) } -> return false
        isCodex && underlined -> lookup()
        else -> return false
    }
    return true
}

@Composable
internal fun EinkTerminalPreview(
    viewport: TerminalViewport,
    terminal: RemoteTerminal?,
    host: String,
    files: RemoteFiles?,
    isCodex: Boolean,
    onRecent: (List<RecentMediaItem>) -> Unit,
) {
    var pending by remember(terminal, host) { mutableStateOf<MediaTap?>(null) }
    var target by remember(terminal, host) { mutableStateOf<PreviewTarget?>(null) }
    DisposableEffect(viewport, terminal, host, isCodex) {
        viewport.terminalView.installPreviewClicks { col, row, line ->
            val tap = readTap(viewport.terminalView.mEmulator, col, row, line)
            val osc = terminal?.capturedOscLinks(includeFiles = true).orEmpty()
            tap.intercept(osc, host, isCodex, { target = it }, { pending = tap })
        }
        onDispose {
            viewport.terminalView.setTapInterceptor(null)
            viewport.terminalView.setOnTouchListener(null)
        }
    }
    target?.let {
        EinkMediaPreviewDialog(it, files, LocalContext.current) { target = null }
    }
    val tap = pending ?: return
    var retry by remember(tap) { mutableStateOf(0) }
    var choices by remember(tap, retry) { mutableStateOf<List<RecentMediaItem>?>(null) }
    fun select(item: RecentMediaItem) {
        pending = null
        target = PreviewTarget.RemoteUrl(item.fullUrl, item.fullUrl, item.name)
    }
    var problem by remember(tap, retry) { mutableStateOf<String?>(null) }
    var showRecent by remember(tap, retry) { mutableStateOf(false) }
    LaunchedEffect(tap, retry) {
        val snapshot = if (tap.underlined && terminal != null) {
            withTimeoutOrNull(2500) {
                try {
                    screenPreviewLinks(terminal.previewScreen())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }.orEmpty()
        } else emptyList()
        val direct = tap.links(snapshot, host)
        val captured = terminal?.capturedOscLinks(includeFiles = true).orEmpty()
        val paths = tap.fileHints(snapshot).ifEmpty { tap.fileHints(captured) }
        if (direct.size == 1 && paths.isEmpty()) {
            pending = null
            target = direct.single()
            return@LaunchedEffect
        }
        val result = checkRecent(host)
        problem = result.error
        val recent = result.items
        if (result.error == null) onRecent(recent)
        val matches = if (paths.isNotEmpty()) recent.atPaths(paths) else tap.candidates(recent)
        if (matches.size == 1) {
            select(matches.single())
        } else {
            showRecent = matches.isEmpty() && recent.isNotEmpty()
            choices = if (showRecent) recent else matches
        }
    }
    val options = choices
    AlertDialog(
        onDismissRequest = { pending = null },
        title = { Text(when {
            showRecent -> "找不到對應檔案，請從最近預覽選取"
            options.isNullOrEmpty() -> "手機預覽"
            else -> "請選擇同名檔案"
        }) },
        text = {
            when {
                options == null -> Text("正在取得最新媒體清單…")
                options.isEmpty() -> Text(problem ?: "清單中找不到這個檔案。請更新連結或從頂部的「預覽媒體」選取檔案。")
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (item in options) {
                        Text(item.name + "\n" + item.folder, Modifier.fillMaxWidth()
                            .clickable { select(item) }.padding(vertical = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pending = null }) { Text("關閉") } },
        dismissButton = {
            if (options != null) TextButton(onClick = { retry++ }) { Text("重新整理") }
        },
    )
}
