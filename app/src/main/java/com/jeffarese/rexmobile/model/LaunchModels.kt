package com.jeffarese.rexmobile.model

data class LaunchMachine(
    val hostId: String,
    val hostLabel: String,
    val remoteMachine: String? = null,
    val displayName: String,
    val subtitle: String = "",
    val icon: String? = null,
    val online: Boolean = true,
    val knownFolders: List<String> = emptyList(),
) {
    val key: String get() = if (remoteMachine != null) "$hostId/$remoteMachine" else hostId
}

enum class LaunchKind(
    val id: String,
    val label: String,
    val subtitle: String,
    val glyph: String,
    val command: List<String>?,
    val isAgent: Boolean,
) {
    SHELL("shell", "Shell", "Default shell", "terminal", null, false),
    BASH("bash", "Bash", "Interactive bash", "terminal", listOf("bash"), false),
    CLAUDE("claude", "Claude Code", "Anthropic agent", "claude", listOf("claude"), true),
    CODEX("codex", "Codex", "OpenAI agent", "codex", listOf("codex"), true),
    OPENCODE("opencode", "OpenCode", "Coding agent", "opencode", listOf("opencode"), true),
    GEMINI("gemini", "Gemini", "Google agent", "gemini", listOf("gemini"), true),
    CUSTOM("custom", "Custom", "Any command", "terminal", null, false);

    companion object {
        fun byId(id: String?): LaunchKind = entries.firstOrNull { it.id == id } ?: SHELL
    }
}

data class LaunchRequest(
    val remoteMachine: String? = null,
    val folder: String? = null,
    val kind: LaunchKind = LaunchKind.SHELL,
    val customCommand: String? = null,
    val sessionId: String? = null,
    val label: String? = null,
    val spaceName: String? = null,
)

data class CreatedLaunch(
    val sessionId: String,
    val windowId: String,
    val blockId: String? = null,
)

data class FolderListing(
    val path: String,
    val home: String = "",
    val folders: List<String> = emptyList(),
)
