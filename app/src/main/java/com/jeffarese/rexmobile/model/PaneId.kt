package com.jeffarese.rexmobile.model

/** Block IDs belong to one host. A pane can move to another session on that host. */
internal data class PaneId(val hostId: String, val blockId: String) {
    // Notification tags have to be strings. A length prefix keeps even IDs containing '/' distinct.
    val tag: String get() = "${hostId.length}:$hostId$blockId"
}

internal val Alert.paneId get() = PaneId(hostId, blockId)
internal val PanePrompt.paneId get() = PaneId(hostId, blockId)
