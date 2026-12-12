package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TextStyle

/** A snapshot, never a catalogue. Availability, numbering and shortcuts vary by account and CLI. */
data class AgentPicker(
    val page: Page,
    val rows: List<Choice>,
    val focus: Int,
    val sessionOnly: Boolean,
    val model: String? = null,
    val effort: String? = null,
    val above: Boolean = false,
    val below: Boolean = false,
) {
    enum class Page { CODEX, REASONING, ADVANCED, CLAUDE, GEMINI, OPENCODE }
    data class Choice(val label: String, val current: Boolean, val more: Boolean = false)
    val selected get() = rows[focus]
}

private val option = Regex("""^([›❯●]?)\s*(?:(\d+)\.\s+|([▸▾])\s+)(.+)$""")
private val gap = Regex("""\s{2,}""")
private val effortHint = Regex("""(?i)\b(\w+) effort(?: \(default\))?\s+←/→ to adjust""")

internal fun agentPicker(lines: List<String>, style: ((Int, Int) -> Long)?): AgentPicker? {
    if (style != null && lines.any { "Select model" in it && "esc" in it }) return openCodePicker(lines, style)
    if (lines.any { "Select Model" in it && "│" in it }) return geminiPicker(lines)
    val end = lines.indexOfLast { it.isNotBlank() }
    if (end < 0 || (end downTo maxOf(0, end - 2)).none { "esc" in lines[it].lowercase() }) return null
    val start = (end downTo 0).firstOrNull {
        val s = lines[it].trim()
        s == "Select model" || s == "Select Model and Effort" ||
            s.startsWith("Select Reasoning Level") || s == "Advanced Reasoning"
    } ?: return null
    val body = lines.subList(start, end + 1).map { it.trim().replace('\u00a0', ' ') }
    val page = when (body.first()) {
        "Select model" -> AgentPicker.Page.CLAUDE
        "Select Model and Effort" -> AgentPicker.Page.CODEX
        "Advanced Reasoning" -> AgentPicker.Page.ADVANCED
        else -> AgentPicker.Page.REASONING
    }
    val claude = page == AgentPicker.Page.CLAUDE
    val footer = body.takeLast(3).joinToString(" ").lowercase()
    if ("enter" !in footer || (if (claude) "esc to cancel" else "esc back") !in footer) return null
    var focus = -1
    var lastNumber: Int? = null
    val choices = mutableListOf<AgentPicker.Choice>()
    for (line in body) {
        val (pointer, number, disclosure, text) = option.matchEntire(line)?.destructured ?: continue
        if (pointer.isNotEmpty()) {
            if (focus >= 0 || pointer != (if (claude) "❯" else "›")) return null
            focus = choices.size
        }
        if (number.isNotEmpty()) {
            val n = number.toIntOrNull() ?: return null
            if (lastNumber != null && n != lastNumber + 1) return null
            lastNumber = n
        } else if (!claude || !text.startsWith("More models")) return null
        val title = text.split(gap, 2).first()
        val current = "(current)" in title || '✔' in title || '✓' in title
        val label = title.substringBefore(" (").trimEnd('✔', '✓', ' ')
        if (label.isBlank()) return null
        choices += AgentPicker.Choice(label, current, disclosure.isNotEmpty() || label.startsWith("More reasoning"))
    }
    if (focus < 0 || choices.distinctBy { it.label }.size != choices.size) return null
    val model = if (page == AgentPicker.Page.REASONING) {
        body.takeWhile { !option.matches(it) }.joinToString(" ").substringAfter(" for ", "").trim().ifBlank { null }
    } else null
    return AgentPicker(
        page, choices, focus, "s session" in footer || "s to use this session only" in footer,
        model, body.firstNotNullOfOrNull { effortHint.find(it)?.groupValues?.get(1) },
        above = body.any { it.startsWith("↑") }, below = body.any { it.startsWith("↓") },
    )
}

private val codexStatus = Regex("""(?i)^\s*((?:gpt-|o\d)[\w.\-]*(?: Terra)?)\s+(low|medium|high|xhigh|extra high|max|ultra|persistent|minimal|none)\b""")
private val claudeStatus = Regex("""(?i)\b((?:Opus|Sonnet|Haiku|Fable) [\d.]+)(?:$|@| for | with |\s*·)""")

internal fun footerModel(bottom: List<String>, lines: List<String>): Pair<String, String?>? {
    for (line in bottom.asReversed()) {
        val codex = codexStatus.find(line)
        if (codex != null) return codex.groupValues[1] to codex.groupValues[2]
        if ('│' in line) claudeStatus.find(line)?.let { return it.groupValues[1] to null }
    }
    for (line in lines.asReversed()) {
        if (" with " in line && " effort" in line || "Set model to " in line || "Kept model as " in line) {
            claudeStatus.find(line)?.let { return it.groupValues[1] to null }
        }
    }
    return null
}

private val persistence = Regex("""Remember model for future sessions:\s*(true|false)""")

private fun geminiPicker(lines: List<String>): AgentPicker? {
    val body = lines.map { it.trim().trim('│').trim() }
    val start = body.indexOfLast { it == "Select Model" }
    val end = body.indexOfLast { it.contains("Press Esc to close") }
    if (start < 0 || end <= start || body.drop(end + 1).any { it.isNotBlank() && !it.startsWith("╰") }) return null
    val menu = body.subList(start, end)
    val persist = persistence.find(menu.joinToString(" "))?.groupValues?.get(1) ?: return null
    val options = menu.mapNotNull { option.matchEntire(it)?.groupValues }
    val selected = options.indices.singleOrNull { options[it][1] == "●" } ?: return null
    if (options.withIndex().any { (i, row) -> row[2].toIntOrNull() != i + 1 }) return null
    val rows = options.map { AgentPicker.Choice(it[4], false, it[4].startsWith("Manual")) }
    return AgentPicker(AgentPicker.Page.GEMINI, rows, selected, sessionOnly = persist == "false")
}

/** OpenCode uses a background highlight for focus. The dot marks the saved model, not focus. */
private fun openCodePicker(lines: List<String>, style: (Int, Int) -> Long): AgentPicker? {
    val title = lines.indexOfLast { it.trimStart().startsWith("Select model") && it.trimEnd().endsWith("esc") }
    if (title < 0) return null
    val start = lines.indexOfLast { it.trim() == "Search" }
    val end = lines.indexOfLast { "ctrl+a" in it && "ctrl+f" in it }
    if (start <= title || end <= start) return null
    val background = TextStyle.decodeBackColor(style(start, lines[start].indexOf("Search")))
    val rows = mutableListOf<AgentPicker.Choice>()
    var focus = -1
    for (i in start + 1 until end) {
        val text = lines[i].trim().removePrefix("●").trim()
        if (text.isBlank()) continue
        val cell = style(i, lines[i].indexOf(text))
        if (TextStyle.decodeBackColor(cell) != background) {
            if (focus != -1) return null
            focus = rows.size
        } else if (TextStyle.decodeEffect(cell) and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0) continue
        rows += AgentPicker.Choice(text, lines[i].trimStart().startsWith("●"))
    }
    if (focus < 0 || rows.distinctBy { it.label }.size != rows.size) return null
    return AgentPicker(AgentPicker.Page.OPENCODE, rows, focus, sessionOnly = false, above = true, below = true)
}
