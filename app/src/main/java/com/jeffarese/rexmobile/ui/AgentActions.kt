package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import com.jeffarese.rexmobile.terminal.AgentPicker
import com.jeffarese.rexmobile.terminal.ScreenInfo

/** Only recognized programs get shortcuts. Custom commands and shells must never receive guesses. */
internal enum class Agent(val title: String, val effort: String? = null, val modelLabel: String = "Model") {
    CODEX("Codex", "Effort"),
    CLAUDE("Claude", "Effort"),
    OPENCODE("OpenCode", "Variant"),
    GEMINI("Gemini"),
    ANTIGRAVITY("Antigravity", "Effort"),
    COPILOT("Copilot", modelLabel = "Model & effort"),
    CURSOR("Cursor"),
    PI("Pi", "Thinking"),
    OMP("oh-my-pi", "Thinking"),
    HERMES("Hermes"),
    GROK("Grok", "Effort"),
    GOOSE("Goose"),
    AMP("Amp", modelLabel = "Turn dial");

    val needsModelName get() = this == GROK || this == GOOSE

    fun nativePicker(forEffort: Boolean) = when (this) {
        CODEX, CLAUDE -> true
        OPENCODE, GEMINI -> !forEffort
        else -> false
    }

    fun accepts(menu: AgentPicker) = when (menu.page) {
        AgentPicker.Page.CODEX, AgentPicker.Page.REASONING, AgentPicker.Page.ADVANCED -> this == CODEX
        AgentPicker.Page.CLAUDE -> this == CLAUDE
        AgentPicker.Page.GEMINI -> this == GEMINI
        AgentPicker.Page.OPENCODE -> this == OPENCODE
    }

    fun canOpen(info: ScreenInfo): Boolean =
        info.prompt == null && info.picker == null && !info.interruptible &&
            info.survey == null && (this == CLAUDE || info.claudeInput.isNullOrEmpty()) &&
            (this != CODEX || !info.codexInputBusy)

    /** A local composer draft is independent of the remote terminal's input. */
    fun controls(info: ScreenInfo, ready: Boolean, working: Boolean, blocked: Boolean): AgentAccess {
        val waiting = blocked || info.survey != null || info.prompt != null
        val reason = when {
            !ready -> "Connecting"
            working || info.interruptible -> "After reply"
            blocked -> "Answer first"
            info.picker?.let(::accepts) == true -> null // Reopen the sheet over an existing CLI menu.
            waiting -> "Answer first"
            info.picker != null -> "Menu open"
            !canOpen(info) -> "Input in use"
            else -> null
        }
        // Codex handles Shift+Up/Down directly, even with text in its editor. A question
        // or a selector can consume the same keys, so keep both buttons inert there.
        val step = this == CODEX && ready && !waiting && info.picker == null && info.claudeInput == null
        return AgentAccess(reason, step)
    }

    companion object {
        fun from(program: String) = when (program) {
            "codex", "codex-cli" -> CODEX
            "claude", "claude-code", "claude-cli" -> CLAUDE
            "opencode", "opencode-cli" -> OPENCODE
            "gemini", "gemini-cli" -> GEMINI
            "antigravity", "agy" -> ANTIGRAVITY
            "pi" -> PI
            "omp", "oh-my-pi" -> OMP
            "cursor", "cursor-agent" -> CURSOR
            "copilot" -> COPILOT
            "hermes" -> HERMES
            "grok" -> GROK
            "goose" -> GOOSE
            "amp" -> AMP
            else -> null
        }
    }
}

internal data class AgentAccess(val reason: String?, val canStep: Boolean) {
    val canSelect get() = reason == null
}

internal fun TerminalControls.stepCodexEffort(higher: Boolean) {
    modifiers.clear()
    key(if (higher) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, shift = true)
}

internal fun TerminalControls.openSettings(agent: Agent, effort: Boolean) {
    if (effort && agent.effort == null || !effort && agent.needsModelName) return
    modifiers.clear()
    when (agent) {
        Agent.OPENCODE -> type(if (effort) "\u0014" else "\u0018m") // Ctrl+T / Ctrl+X M
        Agent.PI, Agent.OMP -> if (effort) cycleMode() else type(if (agent == Agent.PI) "\u000c" else "\u001bm")
        Agent.AMP -> type("\u0013")
        Agent.CURSOR -> submit("/models")
        Agent.ANTIGRAVITY, Agent.GROK -> submit(if (effort) "/effort" else "/model")
        Agent.CLAUDE -> type("\u001bp") // Alt+P leaves the remote input intact, including suggestions.
        Agent.CODEX, Agent.GEMINI, Agent.COPILOT, Agent.HERMES, Agent.GOOSE -> submit("/model")
    }
}

internal fun TerminalControls.movePicker(delta: Int, horizontal: Boolean = false) {
    modifiers.clear()
    val code = when {
        horizontal && delta < 0 -> KeyEvent.KEYCODE_DPAD_LEFT
        horizontal -> KeyEvent.KEYCODE_DPAD_RIGHT
        delta < 0 -> KeyEvent.KEYCODE_DPAD_UP
        else -> KeyEvent.KEYCODE_DPAD_DOWN
    }
    repeat(kotlin.math.abs(delta)) { key(code) }
}

private val modelId = Regex("""[a-zA-Z0-9][a-zA-Z0-9._:/@+-]{0,159}""")
internal fun modelCommand(input: String): String? =
    input.takeIf(modelId::matches)?.let { "/model $it" }
