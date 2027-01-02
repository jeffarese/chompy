package com.jeffarese.rexmobile.ui

enum class KeyProfile { TERMINAL, CODEX, CLAUDE, AGENT }

internal const val QUESTIONS = "codex-questions"
internal const val MODE = "claude-mode"
internal const val BACK_TAB = "⇧⇥"

internal data class KeyLayout(val front: List<String>, val extra: List<String>)

/**
 * The single Arrows preference supplies the four individual keys in agent panes.
 * Preserve custom pins, hidden keys, and the order of the remaining keys in the pad.
 */
internal fun keyLayout(profile: KeyProfile, keys: List<String>, shiftTab: Boolean, slots: Int, joystick: Boolean = false): KeyLayout {
    val shown = keys.filter { shiftTab || it != BACK_TAB }
    if (profile == KeyProfile.TERMINAL) return KeyLayout(shown.take(slots), shown.drop(slots))

    val custom = keys != DEFAULT_KEY_BAR_IDS
    val pins = if (custom) shown.take(2) else emptyList()
    val expanded = !joystick && KEY_ARROWS in shown && KEY_ARROWS !in pins
    val available = shown.flatMap {
        if (expanded && it == KEY_ARROWS) listOf("↑", "↓", "←", "→") else listOf(it)
    }.distinct()
    val action = when {
        profile == KeyProfile.CODEX -> QUESTIONS
        profile == KeyProfile.CLAUDE && BACK_TAB in shown -> MODE
        else -> "tab"
    }
    val order = buildList {
        addAll(pins)
        if (!custom) add("esc")
        add(action)
        if (joystick) add(KEY_ARROWS)
        addAll(listOf("↑", "↓", "⏎", "tab", "←", "→"))
        addAll(available)
    }.map { if (action == MODE && it == BACK_TAB) MODE else it }.distinct()
        .filter { it == QUESTIONS || it == MODE || it in available }
    // Keep the horizontal arrows together on the keypad when only one would fit.
    val front = if (order.getOrNull(slots - 1) == "←" && order.getOrNull(slots) == "→" && "←" !in pins) {
        (order - setOf("←", "→")).take(slots)
    } else order.take(slots)
    val extra = available.filterNot { it in front || it == BACK_TAB && MODE in front }
    return KeyLayout(front, extra)
}

private val padGroups = listOf(
    listOf("⇧", "ctrl", "alt", "⌫", "paste"),
    listOf("←", "→", "home", "end", "pgup", "pgdn"),
    listOf("tab", BACK_TAB, "/", "|", "~", "-"),
    listOf("^C", "^D", "^R", "^Z", "^L"),
)

/** Keep related keys together. A user's custom order always takes precedence. */
internal fun keyRows(ids: List<String>, grouped: Boolean, columns: Int): List<List<String>> {
    if (!grouped) return ids.chunked(columns)
    val groups = padGroups.map { group -> group.filter { it in ids } } + listOf(ids - padGroups.flatten().toSet())
    return groups.filter { it.isNotEmpty() }.flatMap { row ->
        if (row.size <= columns) listOf(row) else row.chunked((row.size + 1) / 2)
    }
}
