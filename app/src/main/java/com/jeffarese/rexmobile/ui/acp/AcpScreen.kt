package com.jeffarese.rexmobile.ui.acp

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.LaunchMachine
import com.jeffarese.rexmobile.acp.*
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.ui.*
import kotlinx.coroutines.*

/** Only probe on connection, foreground and pull-to-refresh, never on a stream of pane activity. */
@Composable
internal fun rememberAcpMachines(hosts: List<Pair<HostConnection, HostState>>, refreshing: Boolean): List<LaunchMachine> {
    val machines = remember(hosts) { collectLaunchMachines(hosts) }
    return rememberInstalledAcpMachines(machines, refreshing) { machine ->
        hosts.firstOrNull { it.first.id == machine.hostId }?.let { (conn, host) ->
            conn.acp to host.blocks.values.any { !it.exited }
        }
    }
}

@Composable
internal fun rememberInstalledAcpMachines(
    machines: List<LaunchMachine>,
    refreshing: Boolean,
    probe: (LaunchMachine) -> Pair<AcpTransport, Boolean>?,
): List<LaunchMachine> {
    val owner = LocalLifecycleOwner.current
    val available = mutableListOf<LaunchMachine>()
    for (machine in machines) {
        if (!machine.online) continue
        val (transport, hasTerminal) = probe(machine) ?: continue
        key(transport, machine.remoteMachine, hasTerminal) {
            var installed by remember { mutableStateOf(false) }
            LaunchedEffect(owner, refreshing) {
                if (refreshing) return@LaunchedEffect
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    val result = runCatching { withTimeout(9_000) { transport.installed(machine.remoteMachine) } }
                    ensureActive()
                    installed = result.getOrDefault(false)
                }
            }
            if (installed) available.add(machine)
        }
    }
    return available
}

@Composable
internal fun AcpHomeEntry(machines: List<LaunchMachine>, onOpen: (LaunchMachine) -> Unit) {
    if (machines.isEmpty()) return
    var choosing by remember { mutableStateOf(false) }
    val compact = LocalConfiguration.current.screenWidthDp < 375 || LocalConfiguration.current.fontScale > 1.15f
    Box {
        Box(
            Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) {
                if (machines.size == 1) onOpen(machines.first()) else choosing = true
            }.semantics { contentDescription = "ACP chats" },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.background(style.accent.copy(alpha = .12f), CircleShape).padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!compact) Icon(Icons.Outlined.ChatBubbleOutline, null, tint = style.accent, modifier = Modifier.size(15.dp))
                Text("ACP", color = style.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            machines.forEach { machine ->
                DropdownMenuItem(
                    text = { Text(machine.displayName, color = Rex.text) },
                    leadingIcon = { Icon(Icons.Outlined.Computer, null, tint = Rex.textDim) },
                    onClick = { choosing = false; onOpen(machine) },
                )
            }
        }
    }
}

@Composable
internal fun AcpScreen(
    model: AppModel, host: HostConnection, machine: LaunchMachine, initialFolder: String?, initialAgent: String?, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val hosts by model.connections.collectAsState()
    val state by host.state.collectAsState()
    val online = remember(hosts, state) {
        hosts.any { it === host } && host.launchMachines().any { it.key == machine.key && it.online }
    }
    val client = remember(host, machine.key) {
        AcpClient(host.acp, machine.remoteMachine, model.acpDrafts(host, machine.remoteMachine), "Chompy")
    }
    val s = remember { ChatStyle(model.prefs) }
    val index = client.directory
    var retry by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var requestedAgent by remember { mutableStateOf(initialAgent) }
    var folder by remember { mutableStateOf(initialFolder ?: "~") }
    var settings by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var switchTo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(client, owner, online, retry) {
        if (!online) return@LaunchedEffect
        val program = withContext(Dispatchers.IO) {
            AcpProgram(context.assets.open("acp-client.cjs").bufferedReader().use { it.readText() })
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.run(program) }
    }
    // Consume a launcher request once, even if the host reconnects. A missing
    // or on-demand adapter needs an explicit choice in setup before starting.
    LaunchedEffect(requestedAgent, index, client.connected) {
        val id = requestedAgent ?: return@LaunchedEffect
        if (!client.connected || index == null) return@LaunchedEffect
        requestedAgent = null
        if (index.agent(id)?.lazy == false) {
            if (folder != "~") model.settings.recordLaunchFolder(machine.key, folder)
            client.open(Conversation.new(id, folder))
        } else {
            switchTo = id
            creating = true
        }
    }
    val chat = client.target
    SideEffect {
        if (index != null) s.defaults = index.settings
        s.agentAccent = index?.agent(chat?.agent)?.accent.orEmpty()
    }
    BackHandler(enabled = chat != null) { client.leave() }
    CompositionLocalProvider(LocalChatStyle provides s) {
        Column(
            Modifier.fillMaxSize().background(Rex.bg).statusBarsPadding().navigationBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val warning = if (!online) "This machine is offline." else client.problem
            Column(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                if (chat == null) {
                    DirectoryHeader(machine, onBack, onRefresh = client::refresh, onSettings = { settings = true })
                    if (index == null || warning != null) {
                        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            if (warning == null) CircularProgressIndicator(Modifier.size(24.dp), color = style.accent, strokeWidth = 2.dp)
                            Text(warning ?: "Connecting to Herdr ACP…", color = Rex.textDim,
                                fontSize = 15.sp, modifier = Modifier.padding(vertical = 14.dp))
                            if (warning != null) Primary("Retry") {
                                if (!online && hosts.any { it === host }) host.ensureAlive(force = true)
                                retry++
                            }
                        }
                    } else {
                        ChatDirectory(index, client, onNew = { creating = true }, onHistory = { history = true })
                    }
                } else {
                    ChatPane(client, chat, warning,
                        onRetry = {
                            if (!online && hosts.any { it === host }) host.ensureAlive(force = true)
                            retry++
                        },
                        onNew = { folder = chat.localFolder; creating = true },
                        onSwitch = { folder = chat.localFolder; switchTo = it ?: chat.agent; creating = true },
                        onHistory = { folder = chat.localFolder; history = true },
                        onSettings = { settings = true },
                    )
                }
            }
        }
        if (settings) ChatSettings { settings = false }
        if ((creating || history) && index != null && client.connected) {
            ChatSetup(
                host, machine, index, client, folder, model.settings.recentLaunchFolders(machine.key), history,
                initialAgent = if (history) chat?.agent else switchTo,
                dismiss = { creating = false; switchTo = null; history = false; client.clearHistory() },
                onOpen = { next ->
                    if (next.cwd != "~") model.settings.recordLaunchFolder(machine.key, next.cwd)
                    client.open(next, moveDraft = switchTo != null)
                    creating = false
                    history = false
                    switchTo = null
                },
            )
        }
    }
}

@Composable
private fun DirectoryHeader(machine: LaunchMachine, back: () -> Unit, onRefresh: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", color = Rex.text, onClick = back)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text("ACP chats", color = Rex.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(machine.displayName, fontSize = 13.sp, maxLines = 1, color = Rex.textDim, overflow = TextOverflow.Ellipsis)
        }
        ActionIcon(Icons.Outlined.Refresh, "Refresh chats", onClick = onRefresh)
        ActionIcon(Icons.Outlined.Tune, "Chat settings", onClick = onSettings)
    }
}

@Composable
internal fun ChatDirectory(index: AcpDirectory, client: AcpClient, onNew: () -> Unit, onHistory: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val results = remember(index, query) {
        index.conversations.filter { c ->
            listOf(c.title, c.agent, c.cwd, c.model, c.activity, c.machine).any { it.contains(query.trim(), true) }
        }
    }
    LaunchedEffect(client) {
        while (true) {
            delay(15_000)
            client.refresh()
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 17.dp)) {
        if (index.conversations.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            SearchInput(query, "Search chats, machines or folders") { query = it }
        }
        if (results.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 19.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                WelcomeArt(Modifier.widthIn(max = 270.dp).fillMaxWidth().height(100.dp))
                val title = when {
                    query.isNotBlank() -> "No matching chats"
                    index.agents.isEmpty() -> "No agents available"
                    else -> "Start a conversation"
                }
                Text(title, color = Rex.text, fontWeight = FontWeight.Medium, fontSize = 21.sp)
                if (index.agents.isEmpty()) {
                    Text("Enable an installed agent in Herdr’s ACP settings.", color = Rex.textDim, fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 8.dp))
                } else if (query.isBlank()) {
                    Row(Modifier.padding(top = 18.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        index.agents.forEach { AgentIcon(it.id, 28.dp) }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (active in listOf(true, false)) {
                    val groups = results.filter { it.live == active }.groupBy { it.machine }
                    for ((host, group) in groups) {
                        val title = if (active) "Live sessions" else "Recent chats"
                        item { Label(if (host.isEmpty()) title else "$title · $host") }
                        itemsIndexed(group, key = { i, c -> "$active.$host.$i.${c.id}" }) { _, c ->
                            ChatRow(c, index, client.connected) { client.open(c) }
                        }
                    }
                }
            }
        }
        if (index.agents.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Chip("History", Icons.Outlined.History, enabled = client.connected, onClick = onHistory)
                Primary(if (client.connected) "New chat" else "Reconnecting…", Modifier.weight(1f), Icons.Outlined.Add,
                    enabled = client.connected, onClick = onNew)
            }
        }
    }
}

@Composable
private fun ChatRow(chat: Conversation, index: AcpDirectory, enabled: Boolean, onOpen: () -> Unit) {
    val color = when (chat.status) {
        "blocked" -> Rex.blocked
        "error" -> Rex.error
        "working" -> Rex.working
        "done" -> Rex.done
        else -> Rex.textDim
    }
    Row(
        Modifier.fillMaxWidth().panel(16.dp, if (chat.live && chat.status == "blocked") color else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen).padding(13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentIcon(chat.agent, 32.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(chat.title.ifBlank { index.agent(chat.agent)?.name ?: chat.agent }, color = Rex.text, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(chat.machine.ifEmpty { null }, index.agent(chat.agent)?.name ?: chat.agent, prettyPath(chat.cwd)).joinToString("  ·  "),
                color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (chat.live && chat.activity.isNotEmpty()) {
                Text(chat.activity, color = Rex.palette.readable(color), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (chat.updatedAt > 0) Text(DateUtils.getRelativeTimeSpanString(chat.updatedAt, System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(), color = Rex.textDim,
                fontSize = 11.sp, maxLines = 1, modifier = Modifier.widthIn(max = 76.dp), overflow = TextOverflow.Ellipsis)
            if (chat.hasDraft) Text("Draft", color = style.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            else if (chat.live) Box(Modifier.size(7.dp).background(color, CircleShape))
            else Icon(Icons.Outlined.History, "Resume", tint = Rex.textDim, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ChatSetup(
    host: HostConnection, machine: LaunchMachine, index: AcpDirectory, client: AcpClient,
    initialPath: String, recent: List<String>, history: Boolean, initialAgent: String?,
    dismiss: () -> Unit, onOpen: (Conversation) -> Unit,
) {
    var folder by remember { mutableStateOf(initialPath) }
    var agentId by remember { mutableStateOf(initialAgent ?: index.agents.firstOrNull()?.id) }
    val agent = index.agent(agentId)
    var browsing by remember { mutableStateOf(false) }
    val path = launchPath(folder).ifBlank { "~" }
    val valid = validFolder(path) && (path == "~" || path.startsWith("~/") || path.startsWith("/"))
    val shortcuts = remember(recent, machine) { shortcutsForFolders(recent, machine.knownFolders) }
    fun choose(value: String) {
        folder = value
        browsing = false
        client.clearHistory()
    }

    ChatSheet(if (history) "Agent history" else "New ACP chat", dismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Label("Folder on ${machine.displayName}")
            Row(Modifier.fillMaxWidth().panel(14.dp, raised = true).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    folder, { choose(it) }, modifier = Modifier.weight(1f).semantics { contentDescription = "Chat folder" },
                    textStyle = TextStyle(fontFamily = Rex.mono, fontSize = 14.sp, color = Rex.text),
                    cursorBrush = SolidColor(style.accent), singleLine = true,
                )
                ActionIcon(Icons.Outlined.FolderOpen, "Browse folders", color = style.accent) { browsing = !browsing }
            }
            if (!valid) Text("Use an absolute path or start with ~/.", color = Rex.blocked, fontSize = 13.sp)
            if (browsing) {
                FolderBrowser(host, machine, path.takeIf { valid }, true, ::choose)
            } else {
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Home", Icons.Outlined.Home, active = path == "~") { choose("~") }
                    (shortcuts.recent + shortcuts.active).take(12).forEach {
                        Chip(it.label, active = path == it.path) { choose(it.path) }
                    }
                }
                Label("Agent")
                if (agentId != null && agent == null) {
                    Text("This agent is unavailable on ${machine.displayName}. Choose another agent.", color = Rex.blocked, fontSize = 13.sp)
                }
                index.agents.forEach { item ->
                    val selected = item.id == agentId
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 5.dp).panel(14.dp,
                            if (selected) style.accent else androidx.compose.ui.graphics.Color.Transparent, raised = true)
                            .clickable { agentId = item.id; client.clearHistory() }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AgentIcon(item.id, 26.dp)
                        Text(item.name, color = Rex.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        if (item.lazy) Text("via npx", color = Rex.textDim, fontSize = 12.sp)
                        if (selected) Icon(Icons.Outlined.Check, "Selected", tint = style.accent, modifier = Modifier.size(19.dp))
                    }
                }
                if (agent?.lazy == true) {
                    Text("This adapter uses npx and may download its package on the host.", color = Rex.textDim, fontSize = 13.sp)
                }
                if (history) {
                    client.history?.let { chats ->
                        Label(if (chats.isEmpty()) "No saved conversations in this folder" else "Saved conversations")
                        chats.forEach { c ->
                            ChatRow(c, index, client.connected) { onOpen(c) }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    client.notice?.let { Text(it, color = Rex.error, fontSize = 14.sp) }
                }
            }
        }
        if (!browsing) {
            Spacer(Modifier.height(12.dp))
            Primary(
                when {
                    client.readingHistory -> "Loading history…"
                    history -> "Find conversations"
                    else -> "Start chat"
                }, Modifier.fillMaxWidth(),
                enabled = valid && agent != null && !client.readingHistory && client.pending == null,
            ) {
                if (agent != null) {
                    if (history) client.findHistory(agent.id, path)
                    else onOpen(Conversation.new(agent.id, path))
                }
            }
        }
    }
}
