package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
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
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostState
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

/**
 * Bottom sheet opened by the "+" button on Home to launch a new terminal or coding agent on any
 * machine and in any folder (typed, picked from active/recent folders, or browsed live on the host).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewLauncherSheet(
    model: AppModel,
    hosts: List<Pair<HostConnection, HostState>>,
    onLaunched: (Target) -> Unit,
    onHosts: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberViewHaptics()
    val recentFolders by model.settings.recentLaunchFolders.flow.collectAsState()

    val machines = remember(hosts) { collectLaunchMachines(hosts) }
    val initialMachineKey = remember(machines) {
        val saved = model.settings.lastLaunchMachineKey.value
        machines.firstOrNull { it.key == saved && it.online }?.key
            ?: machines.firstOrNull { it.online }?.key
            ?: machines.firstOrNull { it.key == saved }?.key
            ?: machines.firstOrNull()?.key
            ?: ""
    }
    var selectedMachineKey by remember { mutableStateOf(initialMachineKey) }
    val selectedMachine = machines.firstOrNull { it.key == selectedMachineKey } ?: machines.firstOrNull()
    val selectedConn = remember(selectedMachine, hosts) {
        selectedMachine?.let { m -> hosts.firstOrNull { it.first.id == m.hostId }?.first }
    }

    var folder by remember { mutableStateOf("") }
    var browsing by remember { mutableStateOf(false) }
    var browseLoading by remember { mutableStateOf(false) }
    var browseError by remember { mutableStateOf<String?>(null) }
    var listing by remember { mutableStateOf<FolderListing?>(null) }

    var kind by remember { mutableStateOf(LaunchKind.byId(model.settings.lastLaunchKind.value)) }
    var customCommand by remember { mutableStateOf("") }
    var launching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Map display path (~/...) back to full path when known so backends without ~ expansion get the exact directory.
    val rawFolderByDisplay = remember(selectedMachine, recentFolders) {
        val m = LinkedHashMap<String, String>()
        selectedMachine?.knownFolders.orEmpty().forEach { raw ->
            val disp = prettyPath(raw) ?: raw
            m.putIfAbsent(disp, raw)
        }
        recentFolders.forEach { raw ->
            val disp = prettyPath(raw) ?: raw
            m.putIfAbsent(disp, raw)
        }
        m
    }
    val quickFolders = remember(rawFolderByDisplay) { rawFolderByDisplay.keys.toList().take(8) }

    fun loadFolders(path: String?) {
        val conn = selectedConn ?: return
        val remote = selectedMachine?.remoteMachine
        browseLoading = true
        browseError = null
        scope.launch {
            val res = runCatching { conn.listFolders(remote, path) }.getOrNull()
            browseLoading = false
            if (res != null) {
                listing = res
            } else {
                browseError = "Couldn't browse folders on ${selectedMachine?.displayName ?: "this host"} — type a path above."
            }
        }
    }

    // Reset browser when switching machines.
    LaunchedEffect(selectedMachineKey) {
        listing = null
        browseError = null
        if (browsing && selectedMachine?.online == true) {
            loadFolders(folder.ifBlank { null })
        }
    }

    fun launchNow() {
        val conn = selectedConn ?: return
        val machine = selectedMachine ?: return
        if (launching) return
        if (kind == LaunchKind.CUSTOM && customCommand.isBlank()) {
            error = "Enter a command to run"
            return
        }
        launching = true
        error = null
        haptics.confirm()
        val rawTyped = folder.trim().takeIf { it.isNotEmpty() }
        val chosenFolder = rawTyped?.let { rawFolderByDisplay[it] ?: it }
        // Match an existing space if the chosen folder matches its folder (nice grouping in Herdr).
        val matchingSpace: String? = null

        scope.launch {
            try {
                val created = conn.launchTerminal(
                    LaunchRequest(
                        remoteMachine = machine.remoteMachine,
                        folder = chosenFolder,
                        kind = kind,
                        customCommand = customCommand.trim().takeIf { it.isNotEmpty() },
                        sessionId = matchingSpace,
                    ),
                )
                model.settings.lastLaunchMachineKey.value = machine.key
                model.settings.lastLaunchKind.value = kind.id
                chosenFolder?.let { model.settings.recordLaunchFolder(it) }
                onDismiss()
                onLaunched(Target(conn.id, created.sessionId, created.windowId, created.blockId))
            } catch (e: Exception) {
                val reason = failureReason(e, conn.state.value.status)
                    ?: e.message?.ifBlank { null }
                    ?: "couldn't start terminal"
                error = reason
            } finally {
                launching = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Rex.surface,
        contentColor = Rex.text,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            // Header
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("New terminal", color = Rex.text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    val preview = listOfNotNull(
                        selectedMachine?.displayName,
                        folder.trim().takeIf { it.isNotEmpty() }?.let { prettyPath(it) ?: it } ?: "~",
                        if (kind == LaunchKind.CUSTOM) customCommand.trim().ifBlank { "Custom" } else kind.label,
                    ).joinToString(" · ")
                    Text(preview, color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "Close", tint = Rex.textDim)
                }
            }

            if (machines.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Rex.bg).padding(16.dp),
                ) {
                    Text("No hosts configured yet", color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Add a host first to open a terminal or start an agent.", color = Rex.textDim, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { onDismiss(); onHosts() }) { Text("Add a host", color = Rex.accent) }
                }
                return@ModalBottomSheet
            }

            // 1. Machine picker
            Spacer(Modifier.height(16.dp))
            SectionLabel("MACHINE")
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                machines.forEach { m ->
                    val selected = m.key == selectedMachine?.key
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .clip(shape)
                            .background(if (selected) Rex.accentSoft else Rex.bg)
                            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Rex.accent else Rex.divider, shape)
                            .clickable {
                                haptics.keyTap()
                                selectedMachineKey = m.key
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (m.icon == "desktop" || m.icon == "studio") Icons.Outlined.Computer else Icons.Outlined.Laptop,
                            null,
                            tint = if (selected) Rex.accent else Rex.textDim,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    m.displayName,
                                    color = Rex.text,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    Modifier.size(7.dp).clip(CircleShape)
                                        .background(if (m.online) Rex.online else Rex.offline),
                                )
                            }
                            if (m.remoteMachine != null) {
                                Text(m.subtitle, color = Rex.textFaint, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 2. Folder picker
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("FOLDER", Modifier.weight(1f))
                val browseActive = browsing
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (browseActive) Rex.accentSoft else Rex.surfaceHigh)
                        .clickable(enabled = selectedMachine?.online == true) {
                            haptics.keyTap()
                            browsing = !browsing
                            if (browsing) loadFolders(folder.ifBlank { null })
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (browseActive) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                        null,
                        tint = if (browseActive) Rex.accent else Rex.textDim,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (browseActive) "Hide browser" else "Browse",
                        color = if (browseActive) Rex.accent else Rex.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Rex.bg)
                    .border(0.5.dp, Rex.divider, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Folder, null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (folder.isEmpty()) {
                        Text("~ (home directory)", color = Rex.textFaint, fontFamily = Rex.mono, fontSize = 14.sp)
                    }
                    BasicTextField(
                        value = folder,
                        onValueChange = { folder = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Rex.text, fontFamily = Rex.mono, fontSize = 14.sp),
                        cursorBrush = SolidColor(Rex.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (browsing) loadFolders(folder.ifBlank { null })
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (folder.isNotEmpty()) {
                    Icon(
                        Icons.Outlined.Close,
                        "Clear folder",
                        tint = Rex.textDim,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable { folder = "" },
                    )
                }
            }

            // Quick folder suggestions from active sessions + recent launches
            if (quickFolders.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuickFolderChip("~", selected = folder.isEmpty() || folder == "~") {
                        haptics.keyTap()
                        folder = ""
                        if (browsing) loadFolders(null)
                    }
                    quickFolders.filterNot { it == "~" }.forEach { f ->
                        val short = f.substringAfterLast('/').ifEmpty { f }
                        QuickFolderChip(
                            label = if (f.length <= 24) f else "…/$short",
                            selected = folder == f || prettyPath(folder) == f,
                        ) {
                            haptics.keyTap()
                            folder = f
                            if (browsing) loadFolders(f)
                        }
                    }
                }
            }

            // Inline live remote folder browser
            AnimatedVisibility(
                visible = browsing,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Rex.bg)
                        .border(0.5.dp, Rex.divider, RoundedCornerShape(14.dp)),
                ) {
                    val curPath = listing?.path.orEmpty()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val parent = curPath.trimEnd('/').substringBeforeLast('/', "").ifEmpty { if (curPath.startsWith("/")) "/" else "" }
                        val canGoUp = curPath.isNotEmpty() && curPath != "/" && parent != curPath
                        if (canGoUp) {
                            IconButton(
                                onClick = {
                                    haptics.keyTap()
                                    folder = prettyPath(parent) ?: parent
                                    loadFolders(parent)
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Parent folder", tint = Rex.textDim, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            prettyPath(curPath) ?: curPath.ifEmpty { "Loading…" },
                            color = Rex.text,
                            fontFamily = Rex.mono,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (curPath.isNotEmpty()) {
                            Text(
                                "Use",
                                color = Rex.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        haptics.keyTap()
                                        folder = prettyPath(curPath) ?: curPath
                                        browsing = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
                    when {
                        browseLoading -> Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("Reading folders…", color = Rex.textDim, fontSize = 13.sp)
                        }
                        browseError != null -> Text(
                            browseError!!,
                            color = Rex.textDim,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                        listing?.folders.isNullOrEmpty() -> Text(
                            "No subfolders here",
                            color = Rex.textFaint,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                        else -> Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            listing!!.folders.forEachIndexed { i, name ->
                                val nextPath = if (curPath == "/") "/$name" else "${curPath.trimEnd('/')}/$name"
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.keyTap()
                                            folder = prettyPath(nextPath) ?: nextPath
                                            loadFolders(nextPath)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Outlined.Folder, null, tint = Rex.accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(name, color = Rex.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Icon(
                                        Icons.Outlined.Check,
                                        "Select $name",
                                        tint = Rex.textDim,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptics.keyTap()
                                                folder = prettyPath(nextPath) ?: nextPath
                                                browsing = false
                                            }
                                            .padding(4.dp),
                                    )
                                    Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textFaint, modifier = Modifier.size(16.dp))
                                }
                                if (i < listing!!.folders.lastIndex) {
                                    HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 38.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 3. Agent or Shell selector
            Spacer(Modifier.height(18.dp))
            SectionLabel("START")
            Spacer(Modifier.height(8.dp))
            val agents = LaunchKind.entries.filter { it.isAgent }
            val shells = LaunchKind.entries.filterNot { it.isAgent }

            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (shells.take(2) + agents + LaunchKind.CUSTOM).forEach { option ->
                    val selected = kind == option
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .clip(shape)
                            .background(if (selected) Rex.accentSoft else Rex.bg)
                            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Rex.accent else Rex.divider, shape)
                            .clickable {
                                haptics.keyTap()
                                kind = option
                                error = null
                            }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProgramIcon(option.glyph, size = 24.dp)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                option.label,
                                color = Rex.text,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                            Text(option.subtitle, color = Rex.textFaint, fontSize = 11.sp)
                        }
                    }
                }
            }

            // Custom command input
            AnimatedVisibility(visible = kind == LaunchKind.CUSTOM) {
                Row(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Rex.bg)
                        .border(0.5.dp, Rex.divider, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Terminal, null, tint = Rex.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (customCommand.isEmpty()) {
                            Text("e.g. claude --continue, htop, npm run dev", color = Rex.textFaint, fontFamily = Rex.mono, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = customCommand,
                            onValueChange = { customCommand = it; error = null },
                            singleLine = true,
                            textStyle = TextStyle(color = Rex.text, fontFamily = Rex.mono, fontSize = 14.sp),
                            cursorBrush = SolidColor(Rex.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { launchNow() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Error / offline status
            val offlineMsg = if (selectedMachine != null && !selectedMachine.online) {
                "${selectedMachine.displayName} is offline right now."
            } else null
            val shownError = error ?: offlineMsg
            if (shownError != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Rex.error.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(shownError, color = Rex.error, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (offlineMsg != null && selectedConn != null) {
                        Text(
                            "Reconnect",
                            color = Rex.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                selectedConn.connect()
                                selectedConn.ensureAlive(force = true)
                            }.padding(start = 8.dp),
                        )
                    }
                }
            }

            // Launch CTA
            Spacer(Modifier.height(18.dp))
            val ctaLabel = when (kind) {
                LaunchKind.SHELL -> "Open Shell"
                LaunchKind.BASH -> "Open Bash"
                LaunchKind.CUSTOM -> "Run command"
                else -> "Start ${kind.label}"
            }
            Button(
                onClick = ::launchNow,
                enabled = !launching && selectedMachine?.online == true && (kind != LaunchKind.CUSTOM || customCommand.isNotBlank()),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Rex.accent,
                    contentColor = Rex.onAccent,
                    disabledContainerColor = Rex.surfaceHigh,
                    disabledContentColor = Rex.textFaint,
                ),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (launching) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Rex.onAccent)
                    Spacer(Modifier.width(10.dp))
                    Text("Starting…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(ctaLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Rex.textFaint,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = modifier,
    )
}

@Composable
private fun QuickFolderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        color = if (selected) Rex.accent else Rex.textDim,
        fontFamily = Rex.mono,
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 200.dp)
            .clip(shape)
            .background(if (selected) Rex.accentSoft else Rex.surfaceHigh)
            .border(0.5.dp, if (selected) Rex.accent else Rex.divider, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
