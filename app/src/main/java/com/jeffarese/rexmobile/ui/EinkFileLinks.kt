package com.jeffarese.rexmobile.ui

import android.view.InputDevice
import android.view.MotionEvent
import com.jeffarese.rexmobile.terminal.view.TerminalView
import java.net.URI

// A Rex VT redraw may change the target directly, or end a label with SGR reset
// and leave the hyperlink open until a later row. Never join two such labels.
private val vtLink = Regex("""\x1b]8;[^;\r\n]*;([^\x07\x1b\r\n]+)(?:\x07|\x1b\\)([^\r\n]*?)(?=\x1b]8;|\x1b\[(?:0)?m|[\r\n]|$)""")
private val vtStyle = Regex("""\x1b\[[0-9;:?]*[ -/]*[@-~]""")
private val fileUrl = Regex("""file:/+[^\s<>"'\x60│]+""", RegexOption.IGNORE_CASE)
private val htmlPath = Regex("""(?:/Users/|/tmp/|~/)[^\s<>"'\x60│]+?\.html?(?![\w.])""", RegexOption.IGNORE_CASE)

internal fun screenPreviewLinks(vt: String): List<Pair<String, String>> =
    vtLink.findAll(vt).mapNotNull {
        val label = it.groupValues[2].replace(vtStyle, "").trim()
        val url = it.groupValues[1]
        if (label.isEmpty() || (!PREVIEW_URL_IN_LINE.matches(url) && previewPath(url) == null)) null
        else label to url
    }.distinct().toList()

// These paths are only hints for matching an already registered item. Never
// hand a file URI to Android, request an arbitrary Mac path, or send it to /recent.
internal fun previewPath(value: String): String? {
    val path = when {
        value.startsWith("file:/", true) -> {
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            if (uri.authority != null && !uri.authority.equals("localhost", true)) return null
            uri.path ?: return null
        }
        value.startsWith('/') || value.startsWith("~/") -> value
        else -> return null
    }
    if (path.any { it.isISOControl() } || path.split('/').any { it == "." || it == ".." }) return null
    return path.takeIf { looksLikeMediaUrl(it) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
}

internal fun MediaTap.fileHints(links: List<Pair<String, String>>): Set<String> {
    val visible = fileUrl.findAll(text).firstOrNull { index in it.range }
    if (visible != null) return setOfNotNull(previewPath(visible.value.trimEnd(')', ']', ',', '。')))
    val html = htmlPath.findAll(text).firstOrNull { index in it.range }
    if (html != null) return setOfNotNull(previewPath(html.value))
    return links.mapNotNull { (label, url) -> if (containsLabel(label)) previewPath(url) else null }.toSet()
}

internal fun List<RecentMediaItem>.atPaths(paths: Set<String>): List<RecentMediaItem> =
    filter { item ->
        val relative = (item.folder.trim('/') + "/" + item.name).removePrefix("./")
        paths.any { it.endsWith("/" + relative.trimStart('/')) }
    }.distinctBy { it.id }

// Mouse / trackpad input takes a different Android path and sends mouse-down
// before the finger gesture recognizer runs. Consume the whole matching gesture.
internal fun TerminalView.installPreviewClicks(intercept: TerminalView.TapInterceptor) {
    setTapInterceptor(intercept)
    var captured = false
    setOnTouchListener { _, event ->
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return@setOnTouchListener false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            captured = false
            val emu = mEmulator ?: return@setOnTouchListener false
            if (!emu.isMouseTrackingActive || isSelectingText ||
                event.isButtonPressed(MotionEvent.BUTTON_SECONDARY) ||
                event.isButtonPressed(MotionEvent.BUTTON_TERTIARY)) return@setOnTouchListener false
            val (col, row) = getColumnAndRow(event, true)
            if (row !in -emu.screen.activeTranscriptRows until emu.mRows) return@setOnTouchListener false
            captured = intercept.onTapCell(col, row, emu.screen.getSelectedText(0, row, emu.mColumns, row))
        }
        val consume = captured
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) captured = false
        consume
    }
}
