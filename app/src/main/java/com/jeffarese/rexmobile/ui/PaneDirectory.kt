package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.PaneId
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.model.HostConnection

/** Local metadata only. Never search a draft, the terminal contents, or a connection address here. */
internal data class PaneRow(
    val id: PaneId,
    val target: Target,
    val title: String,
    val machine: String,
    val space: String?,
    val folder: String?,
    val program: String,
    val group: BoardGroup?,
    val online: Boolean,
    val hasAgent: Boolean,
    private val fields: List<String>,
) {
    fun matches(words: List<String>): Boolean =
        words.all { word -> fields.any { it.contains(word, ignoreCase = true) } }

    fun source(showSpace: Boolean, showPath: Boolean): String =
        listOfNotNull(machine, space?.takeIf { showSpace }, folder?.takeIf { showPath })
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

private val spaces = Regex("\\s+")
internal fun searchWords(query: String): List<String> = query.trim().split(spaces).filter(String::isNotEmpty).distinct()

/** One result per terminal, including every individual pane of a split window. */
internal fun paneRows(host: HostConnection, state: HostState): List<PaneRow> =
    paneRows(host.id, host.config.label, state)

internal fun paneRows(hostId: String, hostLabel: String, state: HostState): List<PaneRow> = buildList {
    val sessions = state.sessions.associateBy { it.sessionId }
    val seen = HashSet<String>()
    for ((sid, view) in state.views) {
        val session = sessions[sid]
        val label = view.label ?: session?.label
        for (window in view.windows.orEmpty()) {
            for (block in window.terminalBlocks) {
                val bid = block.blockId
                val meta = state.blocks[bid]
                if (meta?.exited == true || !seen.add(bid)) continue
                val title = windowTitle(window, meta)
                val program = programOf(meta)
                val rawFolder = meta?.pwd
                val folder = prettyPath(rawFolder)
                val machine = hostLabel
                val space = label
                val group = when (meta?.status?.state) {
                    "blocked" -> BoardGroup.NEEDS_YOU
                    "working" -> BoardGroup.WORKING
                    "error" -> BoardGroup.FAILED
                    "done" -> BoardGroup.DONE
                    else -> if (meta?.unseen == true) BoardGroup.NEEDS_YOU else null
                }
                val fields = buildList {
                    addAll(listOfNotNull(
                        title, hostLabel, machine, space, label, window.label, rawFolder, folder,
                        meta?.title, meta?.process, program, displayProgram(meta), group?.label,
                    ))
                    for (status in meta?.statuses.orEmpty()) {
                        addAll(listOfNotNull(status.title, status.msg, status.state, status.app, status.effectiveApp))
                    }
                }
                add(PaneRow(
                    PaneId(hostId, bid), Target(hostId, sid, window.windowId, bid), title, machine, space,
                    folder, program, group, state.status == ConnStatus.ONLINE,
                    !meta?.statuses.isNullOrEmpty(), fields,
                ))
            }
        }
    }
}

/** Find recent visits by ID in the live directory, so closed, moved and renamed panes stay accurate. */
internal fun recentRows(rows: List<PaneRow>, recent: List<PaneId>): List<PaneRow> {
    val live = rows.associateBy { it.id }
    return recent.mapNotNull(live::get).take(4)
}

/** Capture exactly the pane the row names, even if desktop focus changes before navigation. */
internal fun WindowView.listTarget(hostId: String, sessionId: String, metas: Map<String, BlockMeta>): Target =
    Target(hostId, sessionId, windowId, representativeBlock(this, metas))

/**
 * A launch can return before the host announces the new window. The host can also move
 * a terminal between sessions and replace its temporary tab ID. Only the terminal
 * ID is stable across both changes. A missing target must never borrow a neighbour.
 */
internal fun Target.resolveIn(host: String, state: HostState): Target? {
    if (host != hostId) return null
    val windows = state.views[sessionId]?.windows.orEmpty()
    val expected = windows.firstOrNull { it.windowId == windowId }
    val id = blockId ?: return expected?.let(::shownBlock)?.let { copy(blockId = it) }
    fun WindowView.containsPane() = terminalBlocks.any { it.blockId == id }

    if (expected?.containsPane() == true) return this
    windows.firstOrNull { it.containsPane() }?.let { return copy(windowId = it.windowId) }
    for ((sid, view) in state.views) {
        if (sid == sessionId) continue
        val moved = view.windows.orEmpty().firstOrNull { it.containsPane() } ?: continue
        return copy(sessionId = sid, windowId = moved.windowId)
    }
    return null
}
