package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.terminal.RemoteTerminal

/** Capture once on the view thread. Limit the native row reads even on a very wide terminal. */
internal fun recentOutput(terminal: RemoteTerminal): OutputSnapshot {
    val emu = terminal.session.emulator ?: return OutputSnapshot(emptyList())
    val columns = emu.mColumns
    val rows = emu.mRows
    if (columns <= 0 || rows <= 0) return OutputSnapshot(emptyList())
    val history = emu.screen.activeTranscriptRows
    val budget = (160_000 / columns).coerceIn(1, 1_000)
    val first = maxOf(-history, rows - budget)
    // Join wrapped rows without joining unrelated lines that just happen to be full.
    val text = emu.screen.getSelectedText(0, first, columns - 1, rows - 1, true, false)
    return OutputSnapshot(text.lines().dropLastWhile(String::isBlank))
}

/** Indices refer to this immutable snapshot. The copy action always uses the complete original line. */
internal class OutputSnapshot(val lines: List<String>) {
    fun find(needle: String): List<Int> = lines.indices.reversed().filter { i ->
        if (needle.isEmpty()) lines[i].isNotBlank() else lines[i].contains(needle, ignoreCase = true)
    }

    /** Keep a long log line readable, including when the match is near the end. */
    fun preview(index: Int, needle: String): String {
        val line = lines[index]
        val limit = maxOf(240, needle.length + 64)
        if (line.length <= limit) return line
        val match = line.indexOf(needle, ignoreCase = true).coerceAtLeast(0)
        var start = (match - 44).coerceIn(0, line.length - limit)
        var end = start + limit
        if (start > 0 && line[start].isLowSurrogate()) start--
        if (end < line.length && line[end - 1].isHighSurrogate()) end++
        return (if (start > 0) "…" else "") + line.substring(start, end) + (if (end < line.length) "…" else "")
    }
}
