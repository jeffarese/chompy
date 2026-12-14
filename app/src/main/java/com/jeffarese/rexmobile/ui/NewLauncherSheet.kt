package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.FolderListing
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.LaunchKind
import com.jeffarese.rexmobile.model.LaunchMachine
import com.jeffarese.rexmobile.model.LaunchRequest
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostState
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Deduplicates selectable [LaunchMachine] entries across deduplicated hosts so a machine with a
 * direct connection isn't listed twice as a proxied remote under another host.
 */
internal fun collectLaunchMachines(hosts: List<Pair<HostConnection, HostState>>): List<LaunchMachine> {
    val all = hosts.flatMap { (conn, _) -> conn.launchMachines() }
    val directNames = all.filter { it.remoteMachine == null }.map { it.displayName.lowercase() }.toSet()
    val seen = HashSet<String>()
    val out = mutableListOf<LaunchMachine>()
    // Direct machines first, then proxied remote machines not already represented directly.
    all.filter { it.remoteMachine == null }.forEach { m ->
        if (seen.add(m.key)) out += m
    }
    all.filter { it.remoteMachine != null }.forEach { m ->
        val dedupeKey = m.remoteMachine!!.lowercase()
        if (dedupeKey !in directNames && seen.add("remote:$dedupeKey")) out += m
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewLauncherSheet(
    model: AppModel,
    hosts: List<Pair<HostConnection, HostState>>,
    onLaunched: (Target) -> Unit,
    onHosts: () -> Unit,
    onDismiss: () -> Unit,
    acpMachines: List<LaunchMachine> = emptyList(),
    onAcp: (LaunchMachine, String, String) -> Unit = { _, _, _ -> },
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberViewHaptics()
    val focus = LocalFocusManager.current
    val machines = remember(hosts) { collectLaunchMachines(hosts) }
    var selectedKey by remember {
        val saved = model.settings.lastLaunchMachineKey.value
        mutableStateOf(
            machines.firstOrNull { it.key == saved && it.online }?.key
                ?: machines.firstOrNull { it.online }?.key
                ?: machines.firstOrNull { it.key == saved }?.key
                ?: machines.firstOrNull()?.key,
        )
    }
    // A vanished selection must never silently redirect the request to another machine.
    val machine = machines.firstOrNull { it.key == selectedKey }
    val conn = hosts.firstOrNull { it.first.id == machine?.hostId }?.first
    val active = machine?.online == true && conn != null
    val recent = remember(selectedKey) { selectedKey?.let(model.settings::recentLaunchFolders).orEmpty() }
    val shortcuts = remember(recent, machine?.knownFolders) { shortcutsForFolders(recent, machine?.knownFolders.orEmpty()) }
    var kind by remember { mutableStateOf(LaunchKind.byId(model.settings.lastLaunchKind.value)) }
    var folder by remember(selectedKey, conn) { mutableStateOf("") }
    var command by remember(selectedKey, conn) { mutableStateOf("") }
    var browsing by remember(selectedKey, conn, active) { mutableStateOf(false) }
    var error by remember(selectedKey, conn) { mutableStateOf<String?>(null) }
    var launching by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true, confirmValueChange = { !launching || it != SheetValue.Hidden },
    )
    val destination = launchPath(folder).takeUnless { it.isBlank() || it == "~" }
    val preferAcp by model.settings.launchWithAcp.flow.collectAsState()
    val acpAvailable = machine != null && acpMachines.any { it.key == machine.key }
    val acp = acpAvailable && preferAcp && kind.isAgent
    val pathOk = (folder.isBlank() || validFolder(launchPath(folder))) &&
        (!acp || destination == null || destination.startsWith("/") || destination.startsWith("~/"))
    val ready = active && !launching && !browsing && pathOk && (kind != LaunchKind.CUSTOM || command.isNotBlank())

    fun choose(path: String) {
        if (launching) return
        focus.clearFocus()
        folder = path
        browsing = false
        error = null
    }

    fun launchNow() {
        if (!ready || launching) return
        if (model.connection(machine.hostId) !== conn || conn.launchMachines().none { it.key == machine.key && it.online }) {
            error = "Machine unavailable. Choose a connected machine."
            return
        }
        if (acp) {
            launching = true
            focus.clearFocus()
            haptics.confirm()
            model.settings.lastLaunchMachineKey.value = machine.key
            model.settings.lastLaunchKind.value = kind.id
            onDismiss()
            onAcp(machine, destination ?: "~", kind.id)
            return
        }
        // Capture every field before suspension. No edit, IME action or double tap can alter this request.
        val request = LaunchRequest(
            remoteMachine = machine.remoteMachine, folder = destination, kind = kind,
            customCommand = command.trim().takeIf { kind == LaunchKind.CUSTOM && it.isNotBlank() },
            spaceName = "Chompy",
        )
        launching = true
        error = null
        focus.clearFocus()
        haptics.confirm()
        scope.launch {
            try {
                val created = conn.launchTerminal(request)
                ensureActive()
                model.settings.lastLaunchMachineKey.value = machine.key
                model.settings.lastLaunchKind.value = request.kind.id
                request.folder?.let { model.settings.recordLaunchFolder(machine.key, it) }
                onDismiss()
                onLaunched(Target(conn.id, created.sessionId, created.windowId, created.blockId))
            } catch (e: Exception) {
                ensureActive()
                error = failureReason(e, conn.state.value.status)
                    ?: e.message?.takeIf { it.isNotBlank() } ?: "Couldn’t start a terminal. Check the folder and try again."
            } finally {
                launching = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!launching) onDismiss() }, sheetState = sheet, containerColor = Rex.surface,
        contentColor = Rex.text, shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 18.dp)) {
            val compact = maxHeight < 360.dp
            Column(Modifier.fillMaxWidth().padding(bottom = if (compact) 4.dp else 14.dp)) {
                Column(Modifier.weight(1f, fill = browsing).verticalScroll(rememberScrollState())) form@{
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (acp) "New ACP chat" else "New terminal", color = Rex.text, fontSize = 21.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                        )
                        IconButton(enabled = !launching, onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close", tint = Rex.textDim) }
                    }
                    if (machines.isEmpty()) {
                        Text("Add a host to open a terminal or start an agent.", color = Rex.textDim)
                        TextButton(onClick = { onDismiss(); onHosts() }) { Text("Add a host", color = Rex.accent) }
                        return@form
                    }
                    SectionLabel("MACHINE", Modifier.padding(top = 8.dp, bottom = 8.dp))
                    MachinePicker(machines, selectedKey, enabled = !launching) { next ->
                        if (next != selectedKey) {
                            haptics.keyTap()
                            focus.clearFocus()
                            selectedKey = next
                        }
                    }
                    val unavailable = when {
                        machine == null -> "Choose a machine to continue."
                        !active -> "${machine.displayName} is offline."
                        else -> null
                    }
                    if (unavailable != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(unavailable, color = Rex.blocked, modifier = Modifier.weight(1f))
                            if (conn != null) TextButton(onClick = { conn.connect(); conn.ensureAlive(force = true) }) {
                                Text("Reconnect", color = Rex.accent)
                            }
                        }
                    }
                    Row(Modifier.padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("FOLDER", Modifier.weight(1f))
                        TextButton(
                            enabled = active && !launching && pathOk,
                            onClick = { focus.clearFocus(); browsing = !browsing; error = null },
                        ) {
                            val color = if (active && pathOk && !launching) Rex.accent else Rex.textFaint
                            Icon(if (browsing) Icons.Outlined.FolderOpen else Icons.Outlined.Folder, null, tint = color, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (browsing) "Hide browser" else "Browse", color = color)
                        }
                    }
                    key(selectedKey, conn) {
                        LauncherInput(
                            folder, "Folder", "Home folder (~)", enabled = !launching && machine != null,
                            onChange = { folder = it; browsing = false; error = null },
                        )
                        if (!pathOk) Text(if (acp) "Use an absolute path or start with ~/." else "Enter a folder path on one line.", color = Rex.error, fontSize = 13.sp)
                        FolderChips("Recent", shortcuts.recent, folder, !launching, ::choose)
                        FolderChips("Open", shortcuts.active, folder, !launching, ::choose)
                        if (browsing && active) {
                            FolderBrowser(conn, machine, destination, enabled = !launching, onChoose = ::choose)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("START", Modifier.weight(1f))
                        if (acpAvailable) {
                            Row(
                                Modifier.toggleable(preferAcp, enabled = !launching, role = Role.Switch) {
                                    model.settings.launchWithAcp.value = it
                                }.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("ACP for agents", color = Rex.text, fontSize = 14.sp)
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = preferAcp, onCheckedChange = null, enabled = !launching,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Rex.onAccent, checkedTrackColor = Rex.accent,
                                        uncheckedThumbColor = Rex.textDim, uncheckedTrackColor = Rex.surfaceHigh,
                                        uncheckedBorderColor = Rex.divider,
                                    ),
                                )
                            }
                        }
                    }
                    LaunchKinds(kind, enabled = !launching) { kind = it; error = null }
                    if (kind == LaunchKind.CUSTOM) {
                        Spacer(Modifier.height(9.dp))
                        key(selectedKey, conn) {
                            LauncherInput(
                                command, "Command", "Command to run", enabled = !launching && machine != null,
                                onChange = { command = it; error = null }, onGo = ::launchNow,
                            )
                        }
                    }
                    error?.let { Text(it, color = Rex.error, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp)) }
                }
                if (browsing) {
                    if (!compact) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Outlined.Check, null, tint = Rex.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Select a folder or tap Use for the current one.", color = Rex.textDim, fontSize = 13.sp)
                        }
                    }
                } else if (machines.isNotEmpty()) {
                    LaunchFooter(machine, destination, kind, ready, launching, compact, acp, onLaunch = ::launchNow)
                }
            }
        }
    }
}

@Composable
private fun MachinePicker(machines: List<LaunchMachine>, current: String?, enabled: Boolean, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        machines.forEach { machine ->
            val active = machine.key == current
            val shape = RoundedCornerShape(14.dp)
            Row(
                Modifier.heightIn(min = 48.dp).clip(shape).background(if (active) Rex.accentSoft else Rex.bg)
                    .border(if (active) 1.dp else .5.dp, if (active) Rex.accent else Rex.divider, shape)
                    .semantics { selected = active }
                    .clickable(enabled = enabled, role = Role.Button) { onSelect(machine.key) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    if (machine.icon == "desktop" || machine.icon == "studio") Icons.Outlined.Computer else Icons.Outlined.Laptop,
                    null, tint = if (active) Rex.accent else Rex.textDim, modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(machine.displayName, color = if (active) Rex.accent else Rex.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (machine.remoteMachine != null) Text("via ${machine.hostLabel}", color = Rex.textDim, fontSize = 12.sp)
                }
                Box(Modifier.size(7.dp).background(if (machine.online) Rex.online else Rex.offline, CircleShape)
                    .semantics { contentDescription = if (machine.online) "Online" else "Offline" })
            }
        }
    }
}

@Composable
private fun LauncherInput(
    text: String,
    label: String,
    hint: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
    onGo: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Rex.bg).padding(start = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (onGo == null) Icons.Outlined.Folder else Icons.Outlined.Terminal, null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            text, onValueChange = onChange, enabled = enabled, singleLine = true,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            textStyle = TextStyle(color = Rex.text, fontFamily = Rex.mono, fontSize = 14.sp),
            cursorBrush = SolidColor(Rex.accent),
            keyboardOptions = KeyboardOptions(imeAction = if (onGo == null) ImeAction.Done else ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }, onGo = { onGo?.invoke() }),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, color = Rex.textDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            },
        )
        if (text.isNotEmpty()) IconButton(onClick = { onChange("") }, enabled = enabled) {
            Icon(Icons.Outlined.Close, "Clear ${label.lowercase()}", tint = Rex.textDim, modifier = Modifier.size(18.dp))
        } else Spacer(Modifier.width(13.dp))
    }
}

@Composable
private fun FolderChips(
    label: String,
    shortcuts: List<FolderShortcut>,
    path: String,
    enabled: Boolean,
    onPick: (String) -> Unit,
) {
    if (shortcuts.isEmpty()) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(end = 9.dp))
        key(shortcuts) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(shortcuts, key = { it.path }) { shortcut ->
                    val active = path == shortcut.path
                    Box(
                        Modifier.heightIn(min = 48.dp).clip(CircleShape)
                            .semantics { selected = active; contentDescription = shortcut.path }
                            .clickable(enabled = enabled, role = Role.Button) { onPick(shortcut.path) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            shortcut.label, color = if (active) Rex.accent else Rex.text, fontSize = 13.sp, maxLines = 1,
                            modifier = Modifier.clip(CircleShape).background(if (active) Rex.accentSoft else Rex.surfaceHigh)
                                .border(.5.dp, if (active) Rex.accent else Rex.divider, CircleShape)
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FolderBrowser(
    conn: HostConnection, machine: LaunchMachine, initialPath: String?, enabled: Boolean, onChoose: (String) -> Unit,
) {
    var path by remember { mutableStateOf(initialPath) }
    var attempt by remember { mutableStateOf(0) }
    // A separate composition owns each request. Responses from an old folder or machine never
    // overwrite a more recent listing, even when the underlying transport returns after cancellation.
    key(path, attempt) {
        var loading by remember { mutableStateOf(true) }
        var result by remember { mutableStateOf<FolderListing?>(null) }
        LaunchedEffect(Unit) {
            val listing = try {
                conn.listFolders(machine.remoteMachine, path)
            } catch (_: Exception) {
                null
            }
            ensureActive()
            result = listing?.takeIf { validFolder(it.path) }
            loading = false
        }
        val listing = result
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).background(Rex.bg).border(.5.dp, Rex.divider, shape)) {
            when {
                loading -> Row(
                    Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(17.dp), color = Rex.accent, strokeWidth = 2.dp)
                    Text("Loading folders…", color = Rex.textDim, fontSize = 14.sp)
                }
                listing == null -> Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Can’t browse this folder. Check the path or type it above.", color = Rex.textDim,
                        fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    )
                    TextButton(onClick = { attempt++ }, enabled = enabled) { Text("Retry", color = Rex.accent) }
                }
                else -> FolderList(listing, enabled = enabled, onVisit = { path = it }, onChoose = onChoose)
            }
        }
    }
}

@Composable
internal fun FolderList(listing: FolderListing, enabled: Boolean, onVisit: (String) -> Unit, onChoose: (String) -> Unit) {
    val parent = parentFolder(listing.path)
    var query by remember(listing.path) { mutableStateOf("") }
    val children = remember(listing, query) {
        listing.folders.distinct().filter { it.contains(query, ignoreCase = true) }
            .mapNotNull { name -> childFolder(listing.path, name)?.let { name to it } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (parent != null) onVisit(parent) }, enabled = parent != null && enabled) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Parent folder", tint = if (parent != null) Rex.text else Rex.textFaint, modifier = Modifier.size(18.dp))
        }
        Text(
            listing.path, color = Rex.text, fontFamily = Rex.mono, fontSize = 13.sp, maxLines = 1,
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        )
        TextButton(onClick = { onChoose(listing.path) }, enabled = enabled) { Text("Use", color = Rex.accent) }
    }
    PaneSearch(query, "Filter folders", onChange = { query = it }, surface = Rex.surfaceHigh)
    if (children.isEmpty()) {
        Text(
            if (query.isEmpty()) "No subfolders here" else "No matching folders", color = Rex.textDim,
            fontSize = 14.sp, modifier = Modifier.padding(15.dp),
        )
    } else key(query) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 212.dp)) {
            items(children, key = { it.second }) { (name, child) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Open folder") { onVisit(child) }
                            .padding(start = 14.dp, end = 5.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = Rex.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(name, color = Rex.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onChoose(child) }, enabled = enabled) {
                        Icon(Icons.Outlined.Check, "Select $name", tint = Rex.text, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaunchKinds(kind: LaunchKind, enabled: Boolean, onClick: (LaunchKind) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LaunchKind.entries.forEach { option ->
            val active = kind == option
            val shape = RoundedCornerShape(13.dp)
            Row(
                Modifier.heightIn(min = 48.dp).clip(shape).background(if (active) Rex.accentSoft else Rex.bg)
                    .border(if (active) 1.dp else .5.dp, if (active) Rex.accent else Rex.divider, shape)
                    .semantics { selected = active; contentDescription = option.subtitle }
                    .clickable(enabled = enabled, role = Role.Button) { onClick(option) }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgramIcon(option.glyph, size = 22.dp)
                Spacer(Modifier.width(7.dp))
                Text(option.label, color = if (active) Rex.accent else Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun LaunchFooter(
    machine: LaunchMachine?, folder: String?, kind: LaunchKind, enabled: Boolean, launching: Boolean, compact: Boolean, acp: Boolean,
    onLaunch: () -> Unit,
) {
    if (machine != null) {
        val path = folder ?: "~"
        key(machine.key, path) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(if (machine.online) Rex.online else Rex.offline, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    "${machine.displayName} · $path", color = Rex.textDim, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = if (compact) 26.dp else 66.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
    val label = when (kind) {
        LaunchKind.SHELL -> "Open Shell"
        LaunchKind.BASH -> "Open Bash"
        LaunchKind.CUSTOM -> "Run command"
        else -> if (acp) "Chat with ${kind.label} via ACP" else "Start ${kind.label}"
    }
    Button(
        onClick = onLaunch, enabled = enabled, shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Rex.accent, contentColor = Rex.onAccent, disabledContainerColor = Rex.surfaceHigh,
            disabledContentColor = Rex.textFaint,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 52.dp),
    ) {
        if (launching) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Rex.accent)
        } else Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(7.dp))
        Text(if (launching) "Starting…" else label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Rex.textDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp, modifier = modifier,
    )
}
