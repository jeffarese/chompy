package com.jeffarese.rexmobile.ui

/** A displayed abbreviation is never sent back to a host. Keep each shortcut's actual path. */
internal data class FolderShortcut(val path: String, val label: String)
internal data class FolderShortcuts(val recent: List<FolderShortcut>, val active: List<FolderShortcut>)

internal fun launchPath(value: String): String {
    if (!value.startsWith("file://")) return value
    val rest = value.removePrefix("file://")
    if ('/' !in rest) return ""
    return percentDecode("/" + rest.substringAfter('/'))
}

internal fun validFolder(path: String): Boolean =
    path.isNotBlank() && path.none { it == '\n' || it == '\r' || it == '\u0000' }

internal fun shortcutsForFolders(recent: List<String>, known: List<String>): FolderShortcuts {
    val latest = recent.filter(::validFolder).distinct()
    val open = known.map(::launchPath).filter(::validFolder).distinct().filterNot { it in latest }
    val all = latest + open
    val labels = all.associateWith { prettyPath(it) ?: it }
    val counts = labels.values.groupingBy { it }.eachCount()
    fun shortcut(path: String): FolderShortcut {
        val label = labels.getValue(path)
        return FolderShortcut(path, if (counts[label] == 1) label else path)
    }
    return FolderShortcuts(latest.map(::shortcut), open.map(::shortcut))
}

/** A listing supplies individual child names. Don't let a malformed child select a different path. */
internal fun childFolder(parent: String, name: String): String? {
    if (!validFolder(parent) || !validFolder(name) || name == "." || name == ".." || '/' in name) return null
    return parent.trimEnd('/') + "/" + name
}

internal fun parentFolder(current: String): String? {
    val path = current.trimEnd('/')
    if ('/' !in path) return null
    return path.substringBeforeLast('/').ifEmpty { "/" }
}
