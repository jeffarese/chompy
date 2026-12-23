package com.jeffarese.rexmobile.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.R
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HomeGrouping
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.LaunchMachine
import com.jeffarese.rexmobile.model.Liveness
import com.jeffarese.rexmobile.model.PaneId
import com.jeffarese.rexmobile.model.PanePrompt
import com.jeffarese.rexmobile.model.PanePrompts
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.RexCallException
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.ui.acp.AcpHomeEntry
import com.jeffarese.rexmobile.ui.acp.rememberAcpMachines
import com.jeffarese.rexmobile.ui.onboarding.Problem
import com.jeffarese.rexmobile.ui.onboarding.classify
import com.jeffarese.rexmobile.ui.onboarding.hint
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Where to go when a row is tapped. */
data class Target(val hostId: String, val sessionId: String, val windowId: String, val blockId: String?)

/** How long a host with sessions may be away before Home shows them as out of date. */
private const val STALE_AFTER_MS = 4_000L

/** The longest a pull to refresh waits for the hosts to be back before it names those that aren't. */
internal const val REFRESH_MS = 6_000L

/** The least time it shows that it is refreshing. */
private const val REFRESH_SHOWN_MS = 500L

/** The corners of Home's cards. */
internal val HOME_CARD = 22.dp

/** How wide Home's content grows: on a tablet, an unfolded phone or in landscape, a column in the middle. */
private val MAX_CONTENT_WIDTH = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    model: AppModel, onOpen: (Target) -> Unit, onHosts: () -> Unit, onSettings: () -> Unit = onHosts,
    onAcp: (LaunchMachine, String?, String?) -> Unit = { _, _, _ -> },
) {
    // Current from the first frame, so a restored scroll position isn't lost to an empty list.
    val hosts by model.hostStates.collectAsState()
    // A preference, not just screen state: it stays as the user left it across launches.
    var watchOnly by remember { mutableStateOf(model.prefs.getBoolean("watch_only", false)) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf<BoardGroup?>(null) }
    // Set when the user opens search, so the keyboard comes up then, not when Home comes back with it open.
    var focusSearch by remember { mutableStateOf(false) }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    var refreshing by remember { mutableStateOf(false) }
    // Sessions a new tab is being opened in, so a second tap on "+" doesn't open another.
    var addingTab by remember { mutableStateOf(setOf<String>()) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val context = LocalContext.current
    var updateSheet by remember { mutableStateOf(false) }
    var viewSheet by remember { mutableStateOf(false) }
    var launcherSheet by remember { mutableStateOf(false) }
    val grouping by model.settings.homeGrouping.flow.collectAsState()
    val showSpaces by model.settings.homeShowSpaces.flow.collectAsState()
    val showPaths by model.settings.homeShowPaths.flow.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    // Done and failed cards cleared with a swipe or their group's Clear. They hide at once but are marked seen only
    // when the snackbar goes without an Undo, or Home does, so Undo has nothing to take back.
    val cleared = remember { mutableStateMapOf<String, Cleared>() }
    DisposableEffect(Unit) { onDispose { cleared.values.forEach { it.markSeen(model) } } }
    // The board's cards on screen: the alerts they move for need no banner over them. A card scrolled away still gets one.
    LaunchedEffect(list) {
        snapshotFlow {
            list.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { (it.key as? String)?.removePrefix("agent-")?.takeIf { k -> k != it.key } }
        }.collect { model.cardsOnScreen = it }
    }
    DisposableEffect(Unit) { onDispose { model.cardsOnScreen = emptySet() } }
    // Claude's prompts on the Needs you cards, read while Home shows them, and the answers under way.
    val prompts = remember { BoardPrompts() }
    val haptics = rememberViewHaptics()

    // Going to agents only and back fades through, and comes back to where the list was.
    val listAlpha = remember { Animatable(1f) }
    val before = remember { intArrayOf(0, 0) }
    fun setWatchOnly(on: Boolean) {
        if (on == watchOnly) return
        model.prefs.edit().putBoolean("watch_only", on).apply()
        scope.launch {
            listAlpha.animateTo(0f, tween(90))
            if (on) {
                before[0] = list.firstVisibleItemIndex
                before[1] = list.firstVisibleItemScrollOffset
            }
            watchOnly = on
            // Once the list has the other rows: scrolling the old ones would stop at their end.
            repeat(2) { withFrameNanos {} }
            if (on) list.scrollToItem(0) else list.scrollToItem(before[0], before[1])
            listAlpha.animateTo(1f, tween(180))
        }
    }

    fun openTab(conn: HostConnection, sessionId: String) {
        val key = "${conn.id}/$sessionId"
        if (key in addingTab) return
        addingTab = addingTab + key
        scope.launch {
            val windowId = try {
                attempt(context, conn, "open a tab") { conn.newWindow(sessionId) }
            } finally {
                addingTab = addingTab - key
            }
            if (windowId != null) onOpen(Target(conn.id, sessionId, windowId, null))
        }
    }
    val drag = remember { DragToAdd() }
    fun dropped(on: Drop) {
        haptics.confirm()
        when (on) {
            is Drop.Tab -> model.connection(on.hostId)?.let { openTab(it, on.sessionId) }
            is Drop.Session -> model.connection(on.hostId)?.let { conn ->
                scope.launch {
                    val id = attempt(context, conn, "start a session") { conn.newSession(null) } ?: return@launch
                    // Its first tab follows in an event of its own. Without one in time the session is there on Home all the same.
                    val first = withTimeoutOrNull(REFRESH_MS) {
                        conn.state.mapNotNull { s -> s.views[id]?.windows?.firstOrNull { it.terminalBlocks.isNotEmpty() } }.first()
                    }
                    if (first != null) onOpen(first.listTarget(conn.id, id, conn.state.value.blocks))
                }
            }
            Drop.Cancel -> Unit
        }
    }

    fun clear(entries: List<BoardEntry>) {
        val batch = entries.map { Cleared(it.hostId, it.blockId, it.meta.statuses) }
        batch.forEach { cleared[it.key] = it }
        val message = entries.singleOrNull()?.let { "Cleared “${blockTitle(it.meta)}”" }
            ?: "Cleared ${entries.size} ${entries.first().group.label.lowercase()}"
        // One still up for an earlier clear goes, which settles that one.
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val undone = snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
            batch.forEach { if (undone) cleared.remove(it.key) else it.markSeen(model) }
        }
    }

    /**
     * Answer [e]'s Claude with [option] of [prompt], then say in the snackbar how that went, as its notification
     * would. The answer goes on if Home doesn't: only what Home says of it goes with Home.
     */
    fun answer(e: BoardEntry, prompt: PanePrompt, option: PromptOption) {
        if (e.key in prompts.answering) return
        prompts.answering[e.key] = option
        haptics.confirm()
        scope.launch {
            val result = try {
                model.scope.async {
                    model.connection(prompt.hostId)?.let { model.prompts.answer(it, prompt, option) } ?: PanePrompts.Answer.UNREACHABLE
                }.await()
            } finally {
                prompts.answering.remove(e.key)
            }
            prompts.answered(e, result)
            val message = when (result) {
                PanePrompts.Answer.ANSWERED -> "Answered: ${option.label}"
                PanePrompts.Answer.UNCONFIRMED -> "Sent ${option.label}, but Claude didn't seem to take it"
                PanePrompts.Answer.CHANGED -> "Not answered: the screen has changed since"
                PanePrompts.Answer.UNREACHABLE -> "Not answered: couldn't reach ${e.hostLabel}"
                // The answer under way says how it went.
                PanePrompts.Answer.BUSY -> return@launch
            }
            // Taken, the card leaves once Claude goes on; otherwise the pane is the place to see why.
            val open = if (result == PanePrompts.Answer.ANSWERED) null else "Open"
            snackbar.currentSnackbarData?.dismiss()
            val opened = snackbar.showSnackbar(
                message, actionLabel = open, duration = if (open == null) SnackbarDuration.Short else SnackbarDuration.Long,
            ) == SnackbarResult.ActionPerformed
            if (opened) onOpen(Target(e.hostId, e.sessionId, e.window.windowId, e.blockId))
        }
    }

    // These are temporary views. Leave the user's saved Home layout and agents-only choice alone.
    BackHandler(enabled = searching || statusFilter != null) {
        if (searching) {
            searching = false
            query = ""
        } else statusFilter = null
    }

    val acpMachines = rememberAcpMachines(hosts, refreshing)
    val stale = rememberStaleHosts(hosts)
    val allAgents = remember(hosts, watchOnly) { agentBoard(hosts.map { (c, st) -> c.config to st }, withSeen = watchOnly) }
        // Among agents already seen, a cleared one is just one more of those.
        .mapNotNull { e -> if (cleared[e.key]?.hides(e) != true) e else if (watchOnly) e.copy(unseen = false) else null }
    val words = remember(query) { searchWords(query) }
    val focused = words.isNotEmpty() || statusFilter != null
    val matches = remember(hosts, words) {
        if (words.isEmpty()) emptyList() else hosts.flatMap { (conn, state) ->
            paneRows(conn, state).filter { it.matches(words) }
        }
    }
    val matchingPanes = remember(matches) { matches.mapTo(HashSet()) { it.id } }
    val results = if (words.isEmpty()) allAgents else allAgents.filter { PaneId(it.hostId, it.blockId) in matchingPanes }
    val board = if (statusFilter == null) results else results.filter { it.group == statusFilter }
    val otherPanes = remember(results, matches, watchOnly, statusFilter) {
        if (matches.isEmpty() || statusFilter != null) emptyList() else {
            val cards = results.mapTo(HashSet()) { PaneId(it.hostId, it.blockId) }
            matches.filter { it.id !in cards && (!watchOnly || it.hasAgent) }
        }
    }
    val online = hosts.filter { it.second.status == ConnStatus.ONLINE }.map { it.first.id }.toSet()
    prompts.ReadScreens(model, board, online = online)
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    // Search results are individual panes, independent of how the normal session list is grouped.
    val onBoard = remember(allAgents) { allAgents.map { it.hostId to it.window.windowId }.toSet() }
    val shown = remember(hosts, watchOnly, onBoard, focused) {
        if (focused) emptyList() else hosts.map { (conn, state) ->
            ShownHost(conn, state, state.sessions.map { session ->
                session to state.views[session.sessionId]?.windows.orEmpty().filter { w ->
                    (conn.id to w.windowId) !in onBoard &&
                        (!watchOnly || w.blocks.any { state.blocks[it.blockId]?.statuses?.isNotEmpty() == true })
                }
            })
        }
    }
    val nothingShown = board.isEmpty() && if (focused) {
        otherPanes.isEmpty() && hosts.isNotEmpty()
    } else {
        watchOnly && shown.any { it.state.sessions.isNotEmpty() } && shown.all { h -> h.sessions.all { it.second.isEmpty() } }
    }

    val pullState = rememberPullToRefreshState()
    BoxWithConstraints(Modifier.fillMaxSize().background(Rex.bg)) {
        // Wider than a phone, the list keeps a phone's measure in the middle, and scrolls from anywhere across.
        val side = ((maxWidth - MAX_CONTENT_WIDTH) / 2).coerceAtLeast(0.dp)
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                scope.launch {
                    // Hosts that answer at once would end it before the indicator saw it begin, and leave that hanging there.
                    val turn = launch { delay(REFRESH_SHOWN_MS) }
                    val away = refreshHosts(model.connections.value)
                    turn.join()
                    refreshing = false
                    pullState.animateToHidden()
                    if (away.isNotEmpty()) {
                        Toast.makeText(context, "Still away: ${away.joinToString(", ")}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            state = pullState,
            // Below the status bar, which the list scrolls under.
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState, isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                )
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = listAlpha.value },
                // The end clears the bottom bar, and the keyboard when search has it up.
                contentPadding = PaddingValues(
                    start = side, end = side,
                    bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding() + 88.dp,
                ),
            ) {
                item("title") {
                    Row(
                        Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(painterResource(R.drawable.chompy_head), contentDescription = null, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Chompy", style = MaterialTheme.typography.headlineMedium, fontSize = 26.sp, color = Rex.text)
                        Spacer(Modifier.weight(1f))
                        if (acpMachines.isNotEmpty()) {
                            AcpHomeEntry(acpMachines) { onAcp(it, null, null) }
                            Spacer(Modifier.width(6.dp))
                        }
                        HostCount(online.size, hosts.size, onHosts)
                    }
                }
                item("update") { UpdateCard(model.updater, onOpen = { updateSheet = true }) }
                if (searching) item("search") {
                    PaneSearch(
                        query, "Search hosts, tasks or folders", onChange = { query = it },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        autoFocus = focusSearch, onFocused = { focusSearch = false }, surface = Rex.surface,
                    )
                }
                if (results.isNotEmpty() || statusFilter != null) item("filter") {
                    BoardFilters(results, statusFilter) { selected ->
                        statusFilter = selected
                        scope.launch { list.scrollToItem(0) }
                    }
                }
                val multiHost = hosts.size > 1
                // Agents only is a list of what they are up to, whichever session they are in.
                val effectiveGrouping = when {
                    focused -> HomeGrouping.SPACES
                    watchOnly && grouping == HomeGrouping.SPACES -> HomeGrouping.STATUS
                    else -> grouping
                }

                if (hosts.isEmpty()) item("empty") { EmptyState(onHosts) }

                when (effectiveGrouping) {
                    HomeGrouping.SPACES -> {
                        if (board.isNotEmpty()) {
                            boardSections(board, watchOnly).forEach { (group, entries) ->
                                val clearables = entries.filter { it.clearable }
                                item("board-${group.name}") {
                                    BoardHeader(group, entries.size, onClear = if (clearables.isNotEmpty()) ({ clear(clearables) }) else null, Modifier.animateItem())
                                }
                                itemsIndexed(entries, key = { _, e -> "agent-${e.key}" }) { i, e ->
                                    val entryStale = e.hostId in stale
                                    AgentCard(
                                        e, multiHost, now, first = i == 0, last = i == entries.lastIndex, onOpen,
                                        onClear = if (e.clearable) ({ clear(listOf(e)) }) else null,
                                        prompt = if (e.hostId in online) prompts.promptOf(e) else null,
                                        answering = prompts.answering[e.key],
                                        onAnswer = { p, o -> answer(e, p, o) },
                                        live = !entryStale,
                                        showSpace = showSpaces,
                                        showPath = showPaths,
                                        card = Modifier.dropSpot(drag, "agent-${e.key}", dropFor(e, online)),
                                        modifier = Modifier.animateItem().dimmed(entryStale),
                                    )
                                }
                            }
                            item("board-end") { Spacer(Modifier.height(6.dp)) }
                        }
                        if (nothingShown) item("no-match") {
                            NothingShown(query, watchOnly, statusFilter) {
                                if (focused) {
                                    query = ""
                                    statusFilter = null
                                } else setWatchOnly(false)
                            }
                        }
                        if (otherPanes.isNotEmpty()) {
                            item("other-title") {
                                Text(
                                    "Terminals · ${otherPanes.size}", color = Rex.textDim, fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                )
                            }
                            itemsIndexed(otherPanes, key = { _, pane -> "terminal-${pane.id.tag}" }) { _, pane ->
                                PaneResult(
                                    pane, !model.drafts[pane.id].isNullOrEmpty(), onOpen,
                                    Modifier.padding(horizontal = 16.dp, vertical = 3.dp), showSpaces, showPaths,
                                )
                            }
                        }
                        shown.forEach { (conn, state, sessions) ->
                            val isStale = conn.id in stale
                            val allRemaining = sessions.flatMap { (s, ws) -> ws.map { s.sessionId to it } }
                            val hideEmptyHost = !showSpaces && watchOnly && state.sessions.isNotEmpty() && allRemaining.isEmpty()
                            if (hideEmptyHost) return@forEach
                            item("host-${conn.id}") {
                                val drop = Drop.Session(conn.id, conn.config.label).takeIf { conn.id in online }
                                HostHeader(conn, state, isStale, Modifier.padding(top = 12.dp, start = 16.dp, end = 16.dp).dropSpot(drag, "host-${conn.id}", drop))
                            }
                            if (state.sessions.isEmpty()) {
                                item("host-status-${conn.id}") { HostStatusCard(conn, state) }
                            } else if (!showSpaces) {
                                if (allRemaining.isNotEmpty()) {
                                    item("host-flat-windows-${conn.id}") {
                                        Box(Modifier.dimmed(isStale)) {
                                            MixedWindowGroup(conn, allRemaining, state.blocks, live = !isStale, showPath = showPaths, onOpen = onOpen)
                                        }
                                    }
                                }
                            } else {
                                sessions.forEach { (s, windows) ->
                                    if (watchOnly && windows.isEmpty()) return@forEach
                                    val view = state.views[s.sessionId]
                                    val key = "${conn.id}/${s.sessionId}"
                                    val isCollapsed = key in collapsed
                                    val allOnBoard = windows.isEmpty() && view?.windows.orEmpty().any { w -> (conn.id to w.windowId) in onBoard }
                                    val drop = Drop.Tab(conn.id, s.sessionId, view?.label ?: s.label).takeIf { conn.id in online }
                                    item("session-$key") {
                                        SessionHeader(
                                            label = view?.label ?: s.label,
                                            collapsed = isCollapsed,
                                            count = windows.size,
                                            onBoard = allOnBoard,
                                            adding = key in addingTab,
                                            onToggle = { collapsed = if (key in collapsed) collapsed - key else collapsed + key },
                                            onAdd = { openTab(conn, s.sessionId) },
                                            modifier = Modifier.dimmed(isStale).dropSpot(drag, "session-$key", drop, frame = "windows-$key"),
                                        )
                                    }
                                    item("windows-$key") {
                                        AnimatedVisibility(
                                            !isCollapsed && !allOnBoard, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut(),
                                            modifier = Modifier.dimmed(isStale),
                                        ) {
                                            if (windows.isEmpty()) EmptySession(loaded = view != null)
                                            else WindowGroup(conn, s.sessionId, windows, state.blocks, live = !isStale, showPath = showPaths, onOpen = onOpen, card = Modifier.dropSpot(drag, "windows-$key", drop))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeGrouping.STATUS -> {
                        if (board.isNotEmpty()) {
                            boardSections(board, watchOnly).forEach { (group, entries) ->
                                val clearables = entries.filter { it.clearable }
                                item("board-${group.name}") {
                                    BoardHeader(group, entries.size, onClear = if (clearables.isNotEmpty()) ({ clear(clearables) }) else null, Modifier.animateItem())
                                }
                                itemsIndexed(entries, key = { _, e -> "agent-${e.key}" }) { i, e ->
                                    val entryStale = e.hostId in stale
                                    AgentCard(
                                        e, multiHost, now, first = i == 0, last = i == entries.lastIndex, onOpen,
                                        onClear = if (e.clearable) ({ clear(listOf(e)) }) else null,
                                        prompt = if (e.hostId in online) prompts.promptOf(e) else null,
                                        answering = prompts.answering[e.key],
                                        onAnswer = { p, o -> answer(e, p, o) },
                                        live = !entryStale,
                                        showSpace = showSpaces,
                                        showPath = showPaths,
                                        card = Modifier.dropSpot(drag, "agent-${e.key}", dropFor(e, online)),
                                        modifier = Modifier.animateItem().dimmed(entryStale),
                                    )
                                }
                            }
                        } else if (shown.isNotEmpty()) {
                            item("status-quiet") {
                                QuietAgentsCard(watchOnly = watchOnly, onLaunch = { launcherSheet = true }, onShowAll = { setWatchOnly(false) })
                            }
                        }
                        if (!watchOnly) {
                            val idleItems = collectIdleItems(shown, stale)
                            if (idleItems.isNotEmpty()) {
                                item("status-idle-header") { GroupSectionHeader("Other terminals", idleItems.size) }
                                item("status-idle-list") { FlatItemsCard(idleItems, showHost = multiHost, showSpace = showSpaces, showPath = showPaths, onOpen = onOpen) }
                            }
                        }
                        shown.filter { it.state.sessions.isEmpty() && it.state.status != ConnStatus.ONLINE }.forEach { (conn, state, _) ->
                            item("host-offline-${conn.id}") { HostHeader(conn, state, stale = conn.id in stale) }
                            item("host-offline-card-${conn.id}") { HostStatusCard(conn, state) }
                        }
                    }

                    HomeGrouping.MACHINE -> {
                        val groups = groupByMachine(hosts, stale, board, watchOnly)
                        if (groups.isEmpty() && shown.isNotEmpty()) {
                            item("machine-quiet") { QuietAgentsCard(watchOnly = watchOnly, onLaunch = { launcherSheet = true }, onShowAll = { setWatchOnly(false) }) }
                        }
                        groups.forEach { mg ->
                            item("machine-header-${mg.key}") { MachineGroupHeader(mg.label, mg.icon, mg.status, mg.items.size, mg.stale) }
                            if (mg.items.isEmpty() && mg.emptyHost != null) {
                                item("machine-status-${mg.key}") { HostStatusCard(mg.emptyHost.first, mg.emptyHost.second) }
                            } else {
                                itemsIndexed(mg.items, key = { _, it -> it.boardEntry?.let { e -> "agent-${e.key}" } ?: "machine-item-${mg.key}-${it.key}" }) { idx, entry ->
                                    val first = idx == 0
                                    val last = idx == mg.items.lastIndex
                                    if (entry.boardEntry != null) {
                                        val be = entry.boardEntry
                                        AgentCard(
                                            be, showHost = false, now = now, first = first, last = last, onOpen = onOpen,
                                            onClear = if (be.clearable) ({ clear(listOf(be)) }) else null,
                                            prompt = if (be.hostId in online) prompts.promptOf(be) else null,
                                            answering = prompts.answering[be.key],
                                            onAnswer = { p, o -> answer(be, p, o) },
                                            live = !mg.stale,
                                            showSpace = showSpaces,
                                            showPath = showPaths,
                                            card = Modifier.dropSpot(drag, "agent-${be.key}", dropFor(be, online)),
                                            modifier = Modifier.animateItem().dimmed(mg.stale),
                                        )
                                    } else {
                                        FlatItemRowCard(entry, showHost = false, showSpace = showSpaces, showPath = showPaths, first = first, last = last, onOpen = onOpen, modifier = Modifier.dimmed(mg.stale))
                                    }
                                }
                            }
                        }
                    }

                    HomeGrouping.FLAT -> {
                        val allFlat = collectAllFlatItems(hosts, stale, board, watchOnly)
                        if (allFlat.isEmpty() && shown.isNotEmpty()) {
                            item("flat-quiet") { QuietAgentsCard(watchOnly = watchOnly, onLaunch = { launcherSheet = true }, onShowAll = { setWatchOnly(false) }) }
                        } else {
                            itemsIndexed(allFlat, key = { _, it -> it.boardEntry?.let { e -> "agent-${e.key}" } ?: "flat-${it.key}" }) { idx, entry ->
                                val first = idx == 0
                                val last = idx == allFlat.lastIndex
                                if (entry.boardEntry != null) {
                                    val be = entry.boardEntry
                                    AgentCard(
                                        be, showHost = multiHost, now = now, first = first, last = last, onOpen = onOpen,
                                        onClear = if (be.clearable) ({ clear(listOf(be)) }) else null,
                                        prompt = if (be.hostId in online) prompts.promptOf(be) else null,
                                        answering = prompts.answering[be.key],
                                        onAnswer = { p, o -> answer(be, p, o) },
                                        live = !entry.stale,
                                        showSpace = showSpaces,
                                        showPath = showPaths,
                                        card = Modifier.dropSpot(drag, "agent-${be.key}", dropFor(be, online)),
                                        modifier = Modifier.animateItem().dimmed(entry.stale),
                                    )
                                } else {
                                    FlatItemRowCard(entry, showHost = multiHost, showSpace = showSpaces, showPath = showPaths, first = first, last = last, onOpen = onOpen, modifier = Modifier.dimmed(entry.stale))
                                }
                            }
                        }
                        shown.filter { it.state.sessions.isEmpty() && it.state.status != ConnStatus.ONLINE }.forEach { (conn, state, _) ->
                            item("flat-offline-${conn.id}") { HostHeader(conn, state, stale = conn.id in stale) }
                            item("flat-offline-card-${conn.id}") { HostStatusCard(conn, state) }
                        }
                    }
                }
            }
        }

        // The list scrolls under the status bar and the bottom bar, and fades out on its way under both.
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier.fillMaxWidth().height(top + 18.dp).background(
                Brush.verticalGradient(0f to Rex.bg, (top / (top + 18.dp)) * 0.8f to Rex.bg.copy(alpha = 0.94f), 1f to Rex.bg.copy(alpha = 0f)),
            ),
        )
        val foot = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(foot + 104.dp)
                .background(Brush.verticalGradient(0f to Rex.bg.copy(alpha = 0f), 0.42f to Rex.bg.copy(alpha = 0.95f), 0.62f to Rex.bg)),
        )
        DragToAddEffects(drag, list, top = with(LocalDensity.current) { top.toPx() })
        DragToAddLayer(drag)
        // Where the "+" makes a new session: on the host last used, or else the first that can.
        val newSessionOn = remember(hosts) {
            val able = hosts.map { it.first }.filter { it.id in online }
            val last = model.recentPanes.firstOrNull()?.hostId
            able.firstOrNull { it.id == last } ?: able.firstOrNull()
        }

        val viewCustomized = grouping != HomeGrouping.SPACES || !showSpaces || !showPaths
        BottomBar(
            watchOnly = watchOnly,
            viewCustomized = viewCustomized,
            searching = searching,
            hasUnseen = allAgents.any { it.group == BoardGroup.NEEDS_YOU || (it.unseen && it.group != BoardGroup.WORKING) },
            updatePending = updatePending(model.updater),
            onSettings = onSettings,
            onView = { viewSheet = true },
            onWatch = { setWatchOnly(!watchOnly) },
            onSearch = {
                searching = !searching
                if (searching) {
                    focusSearch = true
                    scope.launch { list.animateScrollToItem(0) }
                } else query = ""
            },
            onAdd = { launcherSheet = true },
            drag = drag,
            newSession = newSessionOn?.let { Drop.Session(it.id, it.config.label) },
            onDrop = ::dropped,
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH),
        )

        // Just above the bottom bar, which is 80dp tall.
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH)
                .navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
        ) { Snackbar(it, containerColor = Rex.surfaceHigh, contentColor = Rex.text, actionColor = Rex.accent) }
    }
    if (updateSheet) UpdateSheet(model.updater, onDismiss = { updateSheet = false })
    if (viewSheet) {
        HomeViewSheet(
            grouping = grouping,
            showSpaces = showSpaces,
            showPaths = showPaths,
            watchOnly = watchOnly,
            onGrouping = { model.settings.homeGrouping.value = it },
            onShowSpaces = { model.settings.homeShowSpaces.value = it },
            onShowPaths = { model.settings.homeShowPaths.value = it },
            onWatchOnly = ::setWatchOnly,
            onDismiss = { viewSheet = false },
        )
    }
    if (launcherSheet) {
        NewLauncherSheet(
            model = model,
            hosts = hosts,
            onLaunched = onOpen,
            acpMachines = acpMachines,
            onAcp = onAcp,
            onHosts = onHosts,
            onDismiss = { launcherSheet = false },
        )
    }
}

/** A "+" dropped on an agent's card opens a tab beside it, in its session. */
private fun dropFor(e: BoardEntry, online: Set<String>): Drop? =
    Drop.Tab(e.hostId, e.sessionId, e.sessionLabel ?: "this session").takeIf { e.hostId in online }

/** A card cleared from the board, and the results it showed, so that a newer one shows again. */
private class Cleared(val hostId: String, val blockId: String, val statuses: List<ProgramStatus>) {
    val key get() = "$hostId/$blockId"
    private var marked = false

    fun hides(e: BoardEntry) = e.meta.statuses == statuses

    /** Once only, and only if the agent still shows what was cleared: what it reported since hasn't been seen. */
    fun markSeen(model: AppModel) {
        if (marked) return
        marked = true
        val conn = model.connection(hostId) ?: return
        if (conn.state.value.blocks[blockId]?.statuses == statuses) conn.markSeen(blockId)
    }
}

/**
 * At the user's asking, a pull to refresh: checks every host's connection, replacing one that doesn't answer,
 * and waits until all are online again, or [REFRESH_MS] at most. Returns the names of those that aren't.
 */
internal suspend fun refreshHosts(connections: List<HostConnection>, timeoutMs: Long = REFRESH_MS): List<String> {
    val checks = connections.map { c ->
        val answer = CompletableDeferred<Liveness>()
        c.connect()
        c.ensureAlive(force = true) { result, _ -> answer.complete(result) }
        c to answer
    }
    withTimeoutOrNull(timeoutMs) {
        checks.forEach { (c, answer) ->
            // One that didn't answer is being replaced, though it may not have gone offline yet.
            if (answer.await() == Liveness.SILENT) c.state.first { it.status != ConnStatus.ONLINE }
            c.state.first { it.status == ConnStatus.ONLINE }
        }
    }
    return connections.filter { it.state.value.status != ConnStatus.ONLINE }.map { it.config.label }
}

/**
 * The hosts whose sessions are shown but which aren't online, so what Home shows of them is out of date.
 * A host joins only after [STALE_AFTER_MS] away, so a quick reconnect on coming back to the app doesn't
 * flash it, and leaves the moment it is back online.
 */
@Composable
private fun rememberStaleHosts(hosts: List<Pair<HostConnection, HostState>>): Set<String> {
    val away = hosts.filter { (_, s) -> s.status != ConnStatus.ONLINE && s.sessions.isNotEmpty() }.map { it.first.id }.toSet()
    var stale by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(away) {
        stale = stale intersect away
        if (!stale.containsAll(away)) {
            delay(STALE_AFTER_MS)
            stale = away
        }
    }
    return stale intersect away
}

/** Faded to half, for a host's rows while what they show is out of date. */
@Composable
private fun Modifier.dimmed(on: Boolean): Modifier {
    val alpha by animateFloatAsState(if (on) 0.5f else 1f, tween(200), label = "dim")
    return graphicsLayer { this.alpha = alpha }
}

/**
 * Runs [call] against [conn]. When it fails or comes back empty, a toast says so, such as "Couldn't open a
 * tab on Studio: not connected", and the result is null.
 */
internal suspend fun <T : Any> attempt(context: Context, conn: HostConnection, what: String, call: suspend () -> T?): T? {
    val failure: Throwable? = try {
        val result = call()
        if (result != null) return result
        null
    } catch (e: TimeoutCancellationException) {
        e
    } catch (e: CancellationException) {
        // Home went away while waiting: there's no one to tell.
        throw e
    } catch (e: Exception) {
        e
    }
    val reason = failureReason(failure, conn.state.value.status)
    Toast.makeText(context, "Couldn't $what on ${conn.config.label}" + (reason?.let { ": $it" } ?: ""), Toast.LENGTH_SHORT).show()
    return null
}

/** Why a call to a host failed, in a few words, or null when there's nothing more to say. */
internal fun failureReason(e: Throwable?, status: ConnStatus): String? = when {
    // Calls wait for the host to come online, so a host that isn't is the reason whatever the exception.
    status != ConnStatus.ONLINE -> "not connected"
    e is TimeoutCancellationException -> "no answer"
    e is RexCallException -> e.error.message.ifBlank { null }
    else -> e?.message?.ifBlank { null }
}

private data class ShownHost(val conn: HostConnection, val state: HostState, val sessions: List<Pair<SessionSummary, List<WindowView>>>)

/** The board's groups, in the order Home shows them: what needs a person first. */
internal enum class BoardGroup(val label: String) { NEEDS_YOU("Needs you"), FAILED("Failed"), DONE("Done"), WORKING("Working") }

/** One agent on the board: a block whose program reports its status (OSC 7501), or has news not yet seen. */
internal data class BoardEntry(
    val hostId: String,
    val hostLabel: String,
    val sessionId: String,
    val sessionLabel: String?,
    val window: WindowView,
    val blockId: String,
    val meta: BlockMeta,
    val group: BoardGroup,
    /** Something the user hasn't looked at yet. */
    val unseen: Boolean = meta.unseen,
) {
    val key get() = "$hostId/$blockId"

    /** Finished one way or the other and not looked at yet, so there is something to clear. */
    val clearable get() = unseen && (group == BoardGroup.FAILED || group == BoardGroup.DONE)
}

/**
 * Every agent worth a look, grouped and ordered. Blocked and working agents stay while they are; a finished or
 * failed one stays until it is seen, since OSC 7501's done means "finished, awaiting review". A bell or
 * notification with no status counts as needing you. Within a group the order is stable, so cards don't
 * reshuffle each time a working agent reports progress: needs you by longest waiting, done and failed by
 * newest, working by name.
 *
 * [withSeen] keeps the finished and failed ones the user has seen too, and agents doing nothing: everything running an
 * agent, for looking back at what they did.
 */
internal fun agentBoard(hosts: List<Pair<HostConfig, HostState>>, withSeen: Boolean = false): List<BoardEntry> = hosts.flatMap { (host, st) ->
    st.views.values.flatMap { v ->
        v.windows.orEmpty().flatMap { w ->
            w.blocks.mapNotNull { b ->
                val m = st.blocks[b.blockId] ?: return@mapNotNull null
                val state = m.status?.state
                val group = when {
                    state == "blocked" -> BoardGroup.NEEDS_YOU
                    state == "working" -> BoardGroup.WORKING
                    !m.unseen -> when {
                        !withSeen || m.statuses.isEmpty() -> null
                        state == "error" -> BoardGroup.FAILED
                        else -> BoardGroup.DONE
                    }
                    state == "error" -> BoardGroup.FAILED
                    state == "done" -> BoardGroup.DONE
                    else -> BoardGroup.NEEDS_YOU
                } ?: return@mapNotNull null
                BoardEntry(host.id, host.label, v.sessionId ?: m.sessionId, v.label, w, b.blockId, m, group)
            }
        }
    }
}.sortedWith(
    compareBy<BoardEntry> { it.group }.thenComparator { a, b ->
        val (ta, tb) = a.meta.status?.updatedAt.orEmpty() to b.meta.status?.updatedAt.orEmpty()
        when (a.group) {
            BoardGroup.NEEDS_YOU -> ta.compareTo(tb)
            BoardGroup.FAILED, BoardGroup.DONE -> tb.compareTo(ta)
            BoardGroup.WORKING -> blockTitle(a.meta).compareTo(blockTitle(b.meta), ignoreCase = true)
        }
    }.thenBy { it.blockId },
)

/** The board as Home's sections. While it shows seen agents too, what is done goes last: that list only grows. */
internal fun boardSections(board: List<BoardEntry>, withSeen: Boolean): List<Pair<BoardGroup, List<BoardEntry>>> =
    board.groupBy { it.group }.toList().sortedBy { (g, _) -> if (withSeen && g == BoardGroup.DONE) BoardGroup.entries.size else g.ordinal }

/** How long ago [updatedAt] (RFC 3339, the server's clock) was, as "now", "4m", "2h" or "3d"; null if it can't be read. */
internal fun since(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}m"
        mins < 24 * 60 -> "${mins / 60}h"
        else -> "${mins / (24 * 60)}d"
    }
}

/** [since] as a screen reader says it: "just now", "4 minutes ago", "1 hour ago". */
internal fun spokenSince(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    fun ago(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        mins < 1 -> "just now"
        mins < 60 -> ago(mins, "minute")
        mins < 24 * 60 -> ago(mins / 60, "hour")
        else -> ago(mins / (24 * 60), "day")
    }
}

private fun minutesSince(updatedAt: String?, now: Long): Long? {
    val then = updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
    // A server clock a little ahead of the phone's reads as now, not as the future.
    return ((now - then) / 60_000).coerceAtLeast(0)
}

@Composable
private fun NothingShown(query: String, watchOnly: Boolean, group: BoardGroup?, onShowAll: () -> Unit) {
    val filtered = query.isNotBlank() || group != null
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(Rex.surface).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            when {
                query.isNotBlank() -> "No matches for “${query.trim()}”"
                group != null -> "No agents in ${group.label}"
                else -> "No agent tabs right now"
            },
            color = Rex.text, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (watchOnly) Text("Only tabs running an agent are shown.", color = Rex.textDim, fontSize = 13.sp)
        TextButton(onClick = onShowAll) { Text(if (filtered) "Clear filters" else "Show all tabs", color = Rex.accent) }
    }
}

internal fun BoardGroup.color() = when (this) {
    BoardGroup.NEEDS_YOU -> Rex.blocked
    BoardGroup.FAILED -> Rex.error
    BoardGroup.DONE -> Rex.done
    BoardGroup.WORKING -> Rex.working
}

/** A group's name and count; [onClear], when set, puts all its cards away. */
@Composable
private fun BoardHeader(group: BoardGroup, count: Int, onClear: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            Text(group.label, color = group.color(), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.width(6.dp))
            Text("$count", color = Rex.textFaint, fontSize = 13.sp)
        }
        // As small as the name beside it, which keeps the header low; Compose still takes taps within 48dp of it.
        if (onClear != null) {
            Text(
                "Clear", color = Rex.textDim, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onClear).padding(horizontal = 6.dp),
            )
        }
    }
}

/**
 * One agent: its program, its task, and what it last said. Waiting, finished and failed cards say how long ago
 * that was; a working one shows its progress when it reports one, and any subtasks under it. A tap opens its
 * terminal, on the very block. The cards of a group join into one rounded box, like a session's tabs below;
 * [first] and [last] round its ends. A swipe either way clears a card that has [onClear].
 *
 * With [prompt], the Claude prompt its pane shows, the card offers its answers too, which [onAnswer] gives;
 * [answering] is the one under way. The rest of the options are a tap away, in the terminal.
 */
@Composable
private fun AgentCard(
    e: BoardEntry,
    showHost: Boolean,
    now: Long,
    first: Boolean,
    last: Boolean,
    onOpen: (Target) -> Unit,
    onClear: (() -> Unit)?,
    prompt: PanePrompt? = null,
    answering: PromptOption? = null,
    onAnswer: (PanePrompt, PromptOption) -> Unit = { _, _ -> },
    live: Boolean = true,
    showSpace: Boolean = true,
    showPath: Boolean = true,
    card: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val status = e.meta.status
    val color = e.group.color()
    val title = blockTitle(e.meta)
    val detail = agentDetail(e.meta, title)
    val shape = RoundedCornerShape(
        topStart = if (first) HOME_CARD else 0.dp, topEnd = if (first) HOME_CARD else 0.dp,
        bottomStart = if (last) HOME_CARD else 0.dp, bottomEnd = if (last) HOME_CARD else 0.dp,
    )
    // Space under the group's box, before the next group's name.
    SwipeToClear(onClear, modifier.padding(start = 16.dp, end = 16.dp, bottom = if (last) 4.dp else 0.dp)) {
        Column(
            card.fillMaxWidth()
                .clip(shape).background(Rex.surface)
                .testTag("agent:${e.blockId}")
                .clickable { onOpen(Target(e.hostId, e.sessionId, e.window.windowId, e.blockId)) }
                .semantics {
                    stateDescription = boardState(e, title, now)
                    if (onClear != null) customActions = listOf(CustomAccessibilityAction("Clear") { onClear(); true })
                },
        ) {
            if (!first) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp, end = 14.dp))
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The group's colour as a dot on the icon's corner, ringed in the card's colour so it sits apart. It
                    // has nothing to say to a screen reader: the card's state says the group.
                    Box {
                        ProgramIcon(programOf(e.meta), size = 26.dp)
                        // One already looked at is left without: what still has a dot is what's new.
                        if (e.unseen || e.group == BoardGroup.NEEDS_YOU || e.group == BoardGroup.WORKING) Box(
                            Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(11.dp)
                                .background(Rex.surface, CircleShape).padding(2.dp).background(color, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (detail != null) {
                            Text(
                                detail, color = if (e.group == BoardGroup.NEEDS_YOU) Rex.blocked else Rex.textDim, fontSize = 13.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Where it runs. The title and message come from the program, so this is what tells a real
                        // agent from a program dressed up as one in another terminal, as OSC 7501 asks.
                        val source = agentSource(e, title, showHost, showSpace = showSpace, showPath = showPath)
                        if (source != null) {
                            Text(source, color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    if (e.group == BoardGroup.WORKING) {
                        if (live) WorkingDots(color = color)
                    }
                    // Spoken in the card's state, in words rather than as "4m".
                    else since(status?.updatedAt, now)?.let { Text(it, color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.clearAndSetSemantics {}) }
                }
                val progress = status?.progress?.takeIf { e.group == BoardGroup.WORKING }
                if (progress != null) {
                    val shown by animateFloatAsState(progress.coerceIn(0, 100) / 100f, tween(400), label = "progress")
                    LinearProgressIndicator(
                        progress = { shown }, color = color, trackColor = Rex.surfaceHigh, strokeCap = StrokeCap.Round,
                        modifier = Modifier.padding(start = 38.dp, top = 8.dp).fillMaxWidth().height(3.dp),
                    )
                }
                Subtasks(e.meta, status, title)
                if (prompt != null) {
                    BoardAnswers(prompt, detail, answering, onAnswer = { onAnswer(prompt, it) }, Modifier.padding(start = 38.dp, top = 10.dp))
                }
            }
        }
    }
}

/**
 * What a screen reader says of an agent's card after what it reads on it: its group, what it waits for when the
 * card doesn't already say, and how long ago, as in "Needs you, waiting for permission, 4 minutes ago".
 */
internal fun boardState(e: BoardEntry, title: String, now: Long): String {
    val status = e.meta.status
    val waitingFor = kindText(status)
        ?.takeIf { e.group == BoardGroup.NEEDS_YOU && status?.kind in setOf("permission", "question", "auth") && it != agentDetail(e.meta, title) }
    val ago = spokenSince(status?.updatedAt, now).takeIf { e.group != BoardGroup.WORKING }
    return listOfNotNull(e.group.label, waitingFor?.replaceFirstChar { it.lowercase() }, ago).joinToString(", ")
}

/** [content], which a swipe either way slides off and clears when [onClear] is set, with "Clear" showing behind it. */
@Composable
private fun SwipeToClear(onClear: (() -> Unit)?, modifier: Modifier, content: @Composable () -> Unit) {
    if (onClear == null) {
        Box(modifier) { content() }
        return
    }
    val density = LocalDensity.current
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    // Not saved with the list's item, as rememberSwipeToDismissBoxState's is: a card back from Undo would come back swiped.
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, density, positionalThreshold = threshold) }
    LaunchedEffect(state.currentValue) { if (state.currentValue != SwipeToDismissBoxValue.Settled) onClear() }
    SwipeToDismissBox(
        state,
        backgroundContent = {
            val direction = state.dismissDirection
            Box(
                Modifier.fillMaxSize().padding(horizontal = 20.dp),
                contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (direction != SwipeToDismissBoxValue.Settled) Text("Clear", color = Rex.textDim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        },
        modifier = modifier,
    ) { content() }
}

/**
 * The line under an agent's title: what it last said, else its notification, else what it waits for when that
 * says more than its group does ("Has a question", not "Waiting for you"). Null rather than repeat the title,
 * as a notification often starts with it, or the group's name, as "Finished" would under Done. What it said
 * may come from the record the title came from, which [subtasks] leaves out.
 */
internal fun agentDetail(meta: BlockMeta, title: String): String? {
    val status = meta.status
    val waitingFor = kindText(status).takeIf { status?.state == "blocked" && status.kind in setOf("permission", "question", "auth") }
    val said = status?.msg?.takeIf { it.isNotBlank() }
        ?: meta.statuses.firstOrNull { isTitled(it, title) }?.msg?.takeIf { it.isNotBlank() }
    return (said ?: withoutTitle(meta.notification, title) ?: waitingFor)?.takeUnless { it.equals(title, ignoreCase = true) }
}

/**
 * The other records the agent reports (build, build/test…) that are doing something. A record titled like the
 * card isn't one: Claude Code reports its task as a record of its own beside the bare working one, and the card
 * already shows that title.
 */
internal fun subtasks(meta: BlockMeta, top: ProgramStatus?, title: String): List<ProgramStatus> =
    meta.statuses.filter { it !== top && it.id != null && it.state != "idle" && !isTitled(it, title) }

private fun isTitled(s: ProgramStatus, title: String) = s.title?.trim().equals(title.trim(), ignoreCase = true)

/** A notification ("title · body") without a leading [title] the card already shows; null if that was all of it. */
internal fun withoutTitle(text: String?, title: String): String? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (t.equals(title, ignoreCase = true)) return null
    val prefix = "$title · "
    return if (t.startsWith(prefix, ignoreCase = true)) t.substring(prefix.length).ifBlank { null } else t
}

/**
 * Where an agent runs: its host when there are several, its session and its folder. A session named like the
 * task or the folder (a session "billing" in ~/src/billing) says nothing more, so it's left out.
 */
internal fun agentSource(
    e: BoardEntry,
    title: String,
    showHost: Boolean,
    showSpace: Boolean = true,
    showPath: Boolean = true,
): String? {
    val path = if (showPath) prettyPath(e.meta.pwd) else null
    val session = if (showSpace) {
        e.sessionLabel?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(title, ignoreCase = true) && !it.equals(prettyPath(e.meta.pwd)?.substringAfterLast('/'), ignoreCase = true)
        }
    } else null
    return listOfNotNull(e.hostLabel.takeIf { showHost }, session, path).joinToString(" · ").ifEmpty { null }
}

/** The agent's [subtasks], a line each, at most three. */
@Composable
private fun Subtasks(meta: BlockMeta, top: ProgramStatus?, title: String) {
    val subs = subtasks(meta, top, title)
    if (subs.isEmpty()) return
    Column(Modifier.padding(start = 38.dp, top = 6.dp)) {
        subs.take(3).forEach { s ->
            val depth = s.id!!.count { it == '/' }
            Row(Modifier.padding(start = (depth * 12).dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor(s.state)))
                Spacer(Modifier.width(8.dp))
                Text(
                    s.title?.takeIf { it.isNotBlank() } ?: s.id.substringAfterLast('/'),
                    color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                val what = s.msg ?: kindText(s) ?: s.progress?.let { "$it%" }
                if (what != null) Text("  $what", color = Rex.textFaint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (subs.size > 3) Text("+${subs.size - 3} more", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun statusColor(state: String) = when (state) {
    "blocked" -> Rex.blocked
    "error" -> Rex.error
    "done" -> Rex.done
    "working" -> Rex.working
    else -> Rex.textFaint
}

private fun kindText(s: ProgramStatus?): String? = when (s?.state) {
    "blocked" -> when (s.kind) {
        "permission" -> "Waiting for permission"
        "question" -> "Has a question"
        "auth" -> "Needs a password"
        else -> "Waiting for you"
    }
    "done" -> "Finished"
    "error" -> "Failed"
    else -> null
}

@Composable
private fun HostHeader(conn: HostConnection, state: HostState, stale: Boolean, modifier: Modifier = Modifier.padding(top = 12.dp, start = 16.dp, end = 16.dp)) {
    var menu by remember { mutableStateOf(false) }
    var newSession by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (conn.config.icon == "desktop" || conn.config.icon == "studio") Icons.Outlined.Computer else Icons.Outlined.Laptop,
                null, tint = Rex.textDim, modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            // A long name ellipsizes rather than pushing the dot and the menu off the row.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    conn.config.label, style = MaterialTheme.typography.titleLarge, color = Rex.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(10.dp))
                ConnectionDot(state.status)
                if (stale) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when (state.status) {
                            ConnStatus.IDLE -> "Paused"
                            ConnStatus.OFFLINE -> "Offline"
                            else -> "Reconnecting"
                        },
                        color = Rex.textFaint,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.MoreHoriz, "Host menu", tint = Rex.textDim) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("New session") }, onClick = { menu = false; newSession = true })
                    DropdownMenuItem(text = { Text("Reconnect") }, onClick = { menu = false; conn.connect(); conn.ensureAlive(force = true) })
                }
            }
        }
        if (stale && state.status == ConnStatus.OFFLINE && state.error != null) {
            Text(
                hint(classify(state.error), conn.config.url, state.error),
                color = Rex.textFaint,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 34.dp, end = 12.dp, bottom = 2.dp),
            )
        }
    }
    if (newSession) NewSessionDialog(conn, onClose = { newSession = false })
}

/** Under an unreachable host's name: that its sessions below are as last seen, and why. */
@Composable
private fun StaleLine(conn: HostConnection, state: HostState) {
    Column(Modifier.padding(start = 34.dp, end = 12.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.status != ConnStatus.IDLE) {
                WaitingSpinner(Modifier.size(10.dp), color = Rex.textDim)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when {
                    state.status == ConnStatus.IDLE -> "Not connected"
                    state.error != null -> "Offline · trying again…"
                    else -> "Reconnecting…"
                },
                color = Rex.textDim, fontSize = 13.sp, maxLines = 1,
            )
        }
        state.error?.let {
            Text(hint(classify(it), conn.config.url, it), color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NewSessionDialog(conn: HostConnection, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // The dialog stays up until the host answers, so a failure can be tried again with the name still there.
    fun create() {
        if (creating) return
        creating = true
        scope.launch {
            val id = try {
                attempt(context, conn, "start a session") { conn.newSession(label) }
            } finally {
                creating = false
            }
            if (id != null) onClose()
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("New session on ${conn.config.label}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            OutlinedTextField(
                label, { label = it }, label = { Text("Name (optional)") }, singleLine = true, enabled = !creating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                modifier = Modifier.focusRequester(focus),
            )
            // Here, in the dialog's own window, where the field is by the time this runs.
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = ::create, enabled = !creating) {
                if (creating) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun ConnectionDot(status: ConnStatus) {
    Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
        when (status) {
            ConnStatus.CONNECTING -> WaitingSpinner(Modifier.size(12.dp), color = Rex.textDim)
            else -> Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    when (status) {
                        ConnStatus.ONLINE -> Rex.online
                        ConnStatus.OFFLINE -> Rex.offline
                        else -> Rex.textFaint
                    },
                ),
            )
        }
    }
}

/** Why a host can't be reached, in terms of what to check, with the connection's own words faint under it. */
@Composable
internal fun HostProblem(error: String, url: String, color: Color = Rex.textDim, fontSize: TextUnit = 14.sp) {
    val problem = classify(error)
    Text(hint(problem, url, error), color = color, fontSize = fontSize)
    // The hint for an error it can't place already quotes it.
    if (problem != Problem.OTHER) {
        Text(error, color = Rex.textFaint, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** In place of the sessions of a host that has none to show. */
@Composable
private fun HostStatusCard(conn: HostConnection, state: HostState) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(Rex.surface).padding(16.dp),
    ) {
        val error = state.error
        when {
            state.status == ConnStatus.ONLINE -> Text("No sessions yet. Start one from the ⋯ menu.", color = Rex.textDim, fontSize = 14.sp)
            // The host keeps its last error while it tries again, so the card stays put between attempts
            // instead of flicking to "Connecting…" and back each time.
            state.status == ConnStatus.OFFLINE || (state.status == ConnStatus.CONNECTING && error != null) -> {
                Text("Can't reach this host", color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                if (error != null) HostProblem(error, conn.config.url)
                else Text("Is Tailscale on, and Rex running there?", color = Rex.textDim, fontSize = 14.sp)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    WaitingSpinner(Modifier.size(12.dp), color = Rex.textFaint)
                    Spacer(Modifier.width(8.dp))
                    Text("Trying again…", color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { conn.connect(); conn.ensureAlive(force = true) }) { Text("Retry", color = Rex.accent) }
                }
            }
            state.status == ConnStatus.CONNECTING -> Row(verticalAlignment = Alignment.CenterVertically) {
                WaitingSpinner(Modifier.size(12.dp), color = Rex.textDim)
                Spacer(Modifier.width(8.dp))
                Text("Connecting…", color = Rex.textDim, fontSize = 14.sp)
            }
            else -> Text("Not connected", color = Rex.textDim, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SessionHeader(
    label: String,
    collapsed: Boolean,
    count: Int,
    onBoard: Boolean,
    adding: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // A session whose tabs are all on the board has nothing here to fold away.
    Row(
        modifier.fillMaxWidth().clickable(enabled = !onBoard, onClick = onToggle).padding(start = 20.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = Rex.textDim, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (onBoard) Text("on the board", color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp))
        else if (collapsed) Text("$count", color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
        // 40dp to tap, next to the chevron; while a tab is being opened it spins and takes no second tap.
        IconButton(onClick = onAdd, enabled = !adding, modifier = Modifier.size(40.dp)) {
            if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
            else Icon(Icons.Outlined.Add, "New tab", tint = Rex.textDim, modifier = Modifier.size(20.dp))
        }
        // Without the chevron, its room keeps "+" in line with the other sessions'.
        if (onBoard) Spacer(Modifier.width(30.dp))
        else Icon(
            Icons.Outlined.ExpandMore, if (collapsed) "Expand" else "Collapse", tint = Rex.textDim,
            modifier = Modifier.padding(end = 10.dp).size(20.dp).rotate(if (collapsed) -90f else 0f),
        )
    }
}

/** A session with no tabs, or whose tabs haven't arrived yet. */
@Composable
private fun EmptySession(loaded: Boolean) {
    Text(
        if (loaded) "No tabs" else "Loading…", color = Rex.textFaint, fontSize = 14.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WindowGroup(
    conn: HostConnection,
    sessionId: String,
    windows: List<WindowView>,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    showPath: Boolean = true,
    card: Modifier = Modifier,
    onOpen: (Target) -> Unit,
) {
    if (windows.isEmpty()) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmClose by remember { mutableStateOf<WindowView?>(null) }
    // Tabs asked to close: they stay, faded, until the host's event removes them.
    var closing by remember { mutableStateOf(setOf<String>()) }
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 2.dp).then(card).fillMaxWidth()
            .clip(RoundedCornerShape(HOME_CARD)).background(Rex.surface).animateContentSize(),
    ) {
        windows.forEachIndexed { i, w ->
            var menu by remember { mutableStateOf(false) }
            val isClosing = w.windowId in closing
            Box {
                WindowRow(
                    w, metas, live = live, closing = isClosing, showPath = showPath,
                    modifier = Modifier.testTag("window:${w.windowId}").combinedClickable(
                        enabled = !isClosing,
                        onClick = { onOpen(w.listTarget(conn.id, sessionId, metas)) },
                        onLongClickLabel = "Close tab",
                        onLongClick = { menu = true },
                    ),
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Close tab", color = Rex.error) }, onClick = { menu = false; confirmClose = w })
                }
            }
            if (i < windows.lastIndex) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp, end = 14.dp))
        }
    }
    confirmClose?.let { w ->
        AlertDialog(
            onDismissRequest = { confirmClose = null },
            title = { Text("Close this tab?") },
            text = { Text("Its programs will be ended on ${conn.config.label}.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClose = null
                    closing = closing + w.windowId
                    scope.launch {
                        if (attempt(context, conn, "close the tab") { conn.closeWindow(sessionId, w.windowId) } == null) {
                            closing = closing - w.windowId
                        }
                    }
                }) { Text("Close", color = Rex.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClose = null }) { Text("Cancel") } },
        )
    }
}

/** One tab. [live] is false while its host is unreachable, when a working agent may well have stopped. */
@Composable
private fun WindowRow(
    w: WindowView,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    closing: Boolean,
    showPath: Boolean = true,
    extraSource: String? = null,
    modifier: Modifier = Modifier,
) {
    val bid = representativeBlock(w, metas)
    val meta = bid?.let { metas[it] }
    val title = windowTitle(w, meta)
    val path = if (showPath) prettyPath(meta?.pwd) else null
    val unseen = w.blocks.any { metas[it.blockId]?.unseen == true }
    val status = meta?.status
    // Working dots would claim the agent is still at it, which an unreachable host can't confirm.
    val showState = !(closing || !live && status?.state == "working")
    Row(
        modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
            .graphicsLayer { alpha = if (closing) 0.5f else 1f }
            .semantics { tabState(status.takeIf { showState }, unseen, closing)?.let { stateDescription = it } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ProgramIcon(programOf(meta))
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(10.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, color = if (meta?.exited == true) Rex.textDim else Rex.text, fontSize = 16.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (path != null && titleIsProgram(meta, title)) {
                    Spacer(Modifier.width(6.dp))
                    Text(path, color = Rex.textFaint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            val notification = withoutTitle(meta?.notification, title)
            val sub = when {
                status?.state == "blocked" -> status.msg ?: kindText(status)
                status?.state == "error" -> status.msg ?: "Failed"
                notification != null -> notification
                else -> listOfNotNull(extraSource, path.takeIf { !titleIsProgram(meta, title) }).joinToString(" · ").ifEmpty { null }
            }
            if (!sub.isNullOrBlank()) {
                Text(
                    sub, color = if (status?.state == "blocked") Rex.blocked else Rex.textFaint, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (w.blocks.size > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 6.dp).clearAndSetSemantics { contentDescription = "${w.blocks.size} panes" },
            ) {
                Icon(Icons.AutoMirrored.Outlined.ViewQuilt, null, tint = Rex.textFaint, modifier = Modifier.size(14.dp))
                Text("${w.blocks.size}", color = Rex.textFaint, fontSize = 12.sp)
            }
        }
        when {
            closing -> CircularProgressIndicator(Modifier.padding(end = 6.dp).size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
            !showState -> Unit
            // The row's state says what the badge shows.
            else -> Box(Modifier.clearAndSetSemantics {}) { StatusBadge(status, false) }
        }
    }
}

/** What a screen reader says of a tab after its name: "Working", "Needs you", "Failed" or "Done", and "new" if unseen. */
internal fun tabState(status: ProgramStatus?, unseen: Boolean, closing: Boolean = false): String? {
    if (closing) return "Closing"
    val state = when (status?.state) {
        "working" -> "Working"
        "blocked" -> "Needs you"
        "error" -> "Failed"
        "done" -> "Done"
        else -> null
    }
    return listOfNotNull(state, "new".takeIf { unseen }).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { null }
}

@Composable
fun StatusBadge(status: ProgramStatus?, unseen: Boolean) {
    when (status?.state) {
        "working" -> WorkingDots(Modifier.padding(end = 6.dp))
        "blocked" -> Box(
            Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(Rex.blocked.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
        ) { Text("Needs you", color = Rex.blocked, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
        "done" -> Icon(Icons.Outlined.Check, "Done", tint = Rex.done, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        "error" -> Box(
            Modifier.padding(end = 6.dp).size(18.dp).clip(CircleShape).background(Rex.error.copy(alpha = 0.2f))
                .clearAndSetSemantics { contentDescription = "Failed" },
            contentAlignment = Alignment.Center,
        ) { Text("!", color = Rex.error, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        else -> if (unseen) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(Rex.unseen))
    }
}

/**
 * Three dots lit in turn while something works. They step a few times a second instead of fading on every frame,
 * so a screen of working agents lets the display slow its refresh rate between steps, and they stand still with
 * the phone's animations off. A screen reader skips them: what they're on says the state.
 */
@Composable
fun WorkingDots(modifier: Modifier = Modifier, color: Color = Rex.working) {
    val context = LocalContext.current
    val still = remember(context) { animationsOff(context) }
    var lit by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(DOTS_STEP_MS)
                lit = (lit + 1) % 3
            }
        }
    }
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            // Read in the layer, so each step only redraws the dots rather than recomposing every row with dots.
            Box(Modifier.size(4.dp).graphicsLayer { alpha = if (still) 1f else dotAlpha(i, lit) }.clip(CircleShape).background(color))
        }
    }
}

/** How long each of [WorkingDots]' steps lasts: a little over three a second. */
private const val DOTS_STEP_MS = 300L

/**
 * A small spinner for waiting on a host, which can go on for hours while it is unreachable. Like [WorkingDots] it
 * turns in steps, an eighth of a turn a few times a second, rather than on every frame as the stock indicator does,
 * so the display can slow its refresh rate between steps; and it stands still with the phone's animations off.
 */
@Composable
fun WaitingSpinner(modifier: Modifier = Modifier, color: Color = Rex.textDim) {
    val context = LocalContext.current
    val still = remember(context) { animationsOff(context) }
    var step by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(SPINNER_STEP_MS)
                step = (step + 1) % 8
            }
        }
    }
    // The arc is drawn as a fixed 75% of a determinate indicator: a screen reader hears it as waiting, as it did the
    // stock indicator, rather than as 75% done.
    Box(modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        CircularProgressIndicator(
            progress = { 0.75f },
            // Read in the layer, so each step only redraws the arc.
            modifier = Modifier.matchParentSize().graphicsLayer { rotationZ = step * 45f },
            color = color,
            strokeWidth = 1.5.dp,
            trackColor = Color.Transparent,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    }
}

/** How long each of [WaitingSpinner]'s eighth turns lasts: a turn takes about a second. */
private const val SPINNER_STEP_MS = 140L

/** The lit dot is full, the one it came from fading, the other faint: a wave that runs left to right. */
internal fun dotAlpha(dot: Int, lit: Int) = when ((lit - dot + 3) % 3) {
    0 -> 1f
    1 -> 0.55f
    else -> 0.25f
}

/** Whether the phone's animations are off: the animator duration scale at 0, as "Remove animations" sets it. */
private fun animationsOff(context: Context) =
    android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

@Composable
private fun EmptyState(onHosts: () -> Unit) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(HOME_CARD)).background(Rex.surface).padding(20.dp),
    ) {
        Text("Connect to a Rex server", style = MaterialTheme.typography.titleMedium, color = Rex.text)
        Spacer(Modifier.height(6.dp))
        Text(
            "Turn on Tailscale serving on your Mac (rex server tailscale on), then add its address, such as studio-rex.tail1234.ts.net.",
            color = Rex.textDim, fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onHosts) { Text("Add a host") }
    }
}

/**
 * Settings at one end; search, the view, agents only and "+" at the other. While "+" is dragged onto a session the
 * bar steps aside: Settings turns into a place for a new session, "+" into one to call it off, and between them it
 * says what letting go would do.
 */
@Composable
private fun BottomBar(
    watchOnly: Boolean,
    viewCustomized: Boolean,
    searching: Boolean,
    hasUnseen: Boolean,
    updatePending: Boolean,
    onSettings: () -> Unit,
    onView: () -> Unit,
    onWatch: () -> Unit,
    onSearch: () -> Unit,
    onAdd: () -> Unit,
    drag: DragToAdd,
    newSession: Drop.Session?,
    onDrop: (Drop) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dragging = drag.active
    val rest by animateFloatAsState(if (dragging) 0f else 1f, tween(140), label = "bar")
    Box(
        // Rides above the keyboard while search has it up.
        modifier.fillMaxWidth().navigationBarsPadding().imePadding().onGloballyPositioned { drag.bar = it }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val onNew = dragging && drag.over == newSession && newSession != null
            BarDisc(
                fill = if (onNew) Rex.accent else Rex.surfaceHigh,
                modifier = Modifier.dropSpot(drag, "new-session", newSession.takeIf { dragging }, inBar = true)
                    .graphicsLayer { if (dragging && newSession == null) alpha = rest },
                onClick = onSettings,
            ) {
                if (dragging && newSession != null) Icon(Icons.Outlined.LibraryAdd, null, tint = if (onNew) Rex.onAccent else Rex.text)
                else Icon(Icons.Outlined.Settings, "Settings", tint = Rex.text)
                if (updatePending && !dragging) BarDot(Rex.accent)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.graphicsLayer { alpha = rest }, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(CircleShape).background(Rex.surfaceHigh.copy(alpha = 0.96f)).border(0.5.dp, Rex.divider, CircleShape)
                        .padding(horizontal = 2.dp),
                ) {
                    Box {
                        IconButton(onClick = onSearch) {
                            Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, "Search", tint = if (searching) Rex.accent else Rex.text)
                        }
                    }
                    Box {
                        IconButton(onClick = onView) {
                            Icon(Icons.Outlined.Tune, "Configure home view", tint = if (viewCustomized) Rex.accent else Rex.text)
                        }
                        if (viewCustomized) BarDot(Rex.accent)
                    }
                }
                Spacer(Modifier.width(10.dp))
                val eye by animateColorAsState(if (watchOnly) Rex.accent else Rex.surfaceHigh, tween(160), label = "eye")
                BarDisc(fill = eye, onClick = onWatch) {
                    Icon(
                        Icons.Outlined.Visibility, if (watchOnly) "Show all tabs" else "Show agents only",
                        tint = if (watchOnly) Rex.onAccent else Rex.text,
                    )
                    // The list itself shows what is new while it is on.
                    if (hasUnseen && !watchOnly) BarDot(Rex.unseen)
                }
            }
            Spacer(Modifier.width(10.dp))
            val cancel = dragging && drag.over == Drop.Cancel
            val add by animateColorAsState(if (!dragging) Rex.accent else if (cancel) Rex.error else Rex.surfaceHigh, tween(140), label = "add")
            Box(
                Modifier.size(52.dp).shadow(if (dragging) 0.dp else 8.dp, CircleShape).clip(CircleShape).background(add)
                    .dropSpot(drag, "cancel", Drop.Cancel.takeIf { dragging }, inBar = true)
                    .clickable(onClick = onAdd).dragsToAdd(drag, onDrop),
                contentAlignment = Alignment.Center,
            ) {
                val turn by animateFloatAsState(if (dragging) 45f else 0f, spring(0.7f, Spring.StiffnessMedium), label = "turn")
                Icon(
                    Icons.Outlined.Add, "New terminal or agent",
                    tint = if (!dragging) Rex.onAccent else if (cancel) Rex.bg else Rex.text, modifier = Modifier.size(26.dp).rotate(turn),
                )
            }
        }
        if (dragging) Text(
            when (val on = drag.over) {
                is Drop.Tab -> "New tab in ${on.session}"
                is Drop.Session -> "New session on ${on.host}"
                Drop.Cancel -> "Cancel"
                null -> "Drop on a session"
            },
            color = if (drag.over is Drop.Tab || drag.over is Drop.Session) Rex.text else Rex.textDim,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 62.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** One round button of the bottom bar. */
@Composable
private fun BarDisc(fill: Color, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape).background(fill.copy(alpha = 0.96f)).border(0.5.dp, Rex.divider, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center, content = content,
    )
}

/** A dot at the top right of a bar button: something new behind it. */
@Composable
private fun BoxScope.BarDot(color: Color) {
    Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp).size(8.dp).clip(CircleShape).background(color))
}

private data class FlatHomeItem(
    val key: String,
    val hostId: String,
    val hostLabel: String,
    val machineLabel: String,
    val sessionId: String,
    val spaceLabel: String?,
    val window: WindowView,
    val metas: Map<String, BlockMeta>,
    val boardEntry: BoardEntry? = null,
    val stale: Boolean = false,
) {
    val urgencyRank: Int get() = when (boardEntry?.group) {
        BoardGroup.NEEDS_YOU -> 0
        BoardGroup.FAILED -> 1
        BoardGroup.DONE -> 2
        BoardGroup.WORKING -> 3
        null -> 4
    }
}

private data class MachineGroup(
    val key: String,
    val label: String,
    val icon: String?,
    val status: ConnStatus,
    val stale: Boolean,
    val items: List<FlatHomeItem>,
    val emptyHost: Pair<HostConnection, HostState>? = null,
)

private fun collectIdleItems(shown: List<ShownHost>, stale: Set<String>): List<FlatHomeItem> = shown.flatMap { (conn, state, sessions) ->
    val isStale = conn.id in stale
    sessions.flatMap { (s, windows) ->
        val viewLabel = state.views[s.sessionId]?.label ?: s.label
        windows.map { w ->
            FlatHomeItem(
                key = "${conn.id}/${s.sessionId}/${w.windowId}",
                hostId = conn.id,
                hostLabel = conn.config.label,
                machineLabel = conn.config.label,
                sessionId = s.sessionId,
                spaceLabel = viewLabel,
                window = w,
                metas = state.blocks,
                boardEntry = null,
                stale = isStale,
            )
        }
    }
}

private fun collectAllFlatItems(
    hosts: List<Pair<HostConnection, HostState>>,
    stale: Set<String>,
    board: List<BoardEntry>,
    watchOnly: Boolean,
): List<FlatHomeItem> {
    val onBoard = board.map { it.hostId to it.blockId }.toSet()
    val stateByHost = hosts.associate { it.first.id to it.second }
    val out = mutableListOf<FlatHomeItem>()
    board.forEach { be ->
        val st = stateByHost[be.hostId] ?: return@forEach
        out += FlatHomeItem(
            key = "agent:${be.key}",
            hostId = be.hostId,
            hostLabel = be.hostLabel,
            machineLabel = be.hostLabel,
            sessionId = be.sessionId,
            spaceLabel = be.sessionLabel,
            window = be.window,
            metas = st.blocks,
            boardEntry = be,
            stale = be.hostId in stale,
        )
    }
    if (!watchOnly) {
        hosts.forEach { (conn, state) ->
            val isStale = conn.id in stale
            state.sessions.forEach { s ->
                val viewLabel = state.views[s.sessionId]?.label ?: s.label
                state.views[s.sessionId]?.windows.orEmpty().forEach { w ->
                    if (w.blocks.any { (conn.id to it.blockId) in onBoard }) return@forEach
                    out += FlatHomeItem(
                        key = "win:${conn.id}/${s.sessionId}/${w.windowId}",
                        hostId = conn.id,
                        hostLabel = conn.config.label,
                        machineLabel = conn.config.label,
                        sessionId = s.sessionId,
                        spaceLabel = viewLabel,
                        window = w,
                        metas = state.blocks,
                        boardEntry = null,
                        stale = isStale,
                    )
                }
            }
        }
    }
    return out.sortedWith(compareBy<FlatHomeItem> { it.urgencyRank }.thenBy { it.machineLabel.lowercase() })
}

private fun groupByMachine(
    hosts: List<Pair<HostConnection, HostState>>,
    stale: Set<String>,
    board: List<BoardEntry>,
    watchOnly: Boolean,
): List<MachineGroup> {
    val all = collectAllFlatItems(hosts, stale, board, watchOnly)
    val byMachine = LinkedHashMap<String, MutableList<FlatHomeItem>>()
    all.forEach { item -> byMachine.getOrPut(item.machineLabel) { mutableListOf() } += item }
    val hostMetaByName = hosts.associateBy { it.first.config.label }
    val out = mutableListOf<MachineGroup>()
    byMachine.forEach { (machine, items) ->
        val hostPair = hostMetaByName[machine] ?: hosts.firstOrNull { it.first.id == items.first().hostId }
        out += MachineGroup(
            key = machine,
            label = machine,
            icon = hostPair?.first?.config?.icon ?: "desktop",
            status = hostPair?.second?.status ?: ConnStatus.ONLINE,
            stale = items.all { it.stale },
            items = items.sortedBy { it.urgencyRank },
        )
    }
    hosts.forEach { pair ->
        val label = pair.first.config.label
        if (label !in byMachine && pair.second.sessions.isEmpty()) {
            out += MachineGroup(
                key = "host:${pair.first.id}",
                label = label,
                icon = pair.first.config.icon,
                status = pair.second.status,
                stale = pair.first.id in stale,
                items = emptyList(),
                emptyHost = pair,
            )
        }
    }
    return out
}

@Composable
private fun GroupSectionHeader(title: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Rex.textDim, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text("$count", color = Rex.textFaint, fontSize = 13.sp)
    }
}

@Composable
private fun MachineGroupHeader(label: String, icon: String?, status: ConnStatus, count: Int, stale: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (icon == "desktop" || icon == "studio") Icons.Outlined.Computer else Icons.Outlined.Laptop,
            null, tint = Rex.textDim, modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = Rex.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        ConnectionDot(status)
        if (stale) {
            Spacer(Modifier.width(8.dp))
            Text(if (status == ConnStatus.OFFLINE) "Offline" else "Reconnecting", color = Rex.textFaint, fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        if (count > 0) Text("$count", color = Rex.textFaint, fontSize = 13.sp)
    }
}

@Composable
private fun MixedWindowGroup(
    conn: HostConnection,
    items: List<Pair<String, WindowView>>,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    showPath: Boolean,
    onOpen: (Target) -> Unit,
) {
    if (items.isEmpty()) return
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 2.dp).fillMaxWidth()
            .clip(RoundedCornerShape(HOME_CARD)).background(Rex.surface),
    ) {
        items.forEachIndexed { i, (sid, w) ->
            WindowRow(
                w, metas, live = live, closing = false, showPath = showPath,
                modifier = Modifier.clickable { onOpen(w.listTarget(conn.id, sid, metas)) },
            )
            if (i < items.lastIndex) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp, end = 14.dp))
        }
    }
}

@Composable
private fun FlatItemsCard(
    items: List<FlatHomeItem>,
    showHost: Boolean,
    showSpace: Boolean,
    showPath: Boolean,
    onOpen: (Target) -> Unit,
) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 2.dp).fillMaxWidth()
            .clip(RoundedCornerShape(HOME_CARD)).background(Rex.surface),
    ) {
        items.forEachIndexed { i, item ->
            val source = listOfNotNull(
                item.machineLabel.takeIf { showHost },
                item.spaceLabel.takeIf { showSpace },
            ).joinToString(" · ").ifEmpty { null }
            WindowRow(
                item.window, item.metas, live = !item.stale, closing = false,
                showPath = showPath, extraSource = source,
                modifier = Modifier.dimmed(item.stale).clickable { onOpen(item.window.listTarget(item.hostId, item.sessionId, item.metas)) },
            )
            if (i < items.lastIndex) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp, end = 14.dp))
        }
    }
}

@Composable
private fun FlatItemRowCard(
    item: FlatHomeItem,
    showHost: Boolean,
    showSpace: Boolean,
    showPath: Boolean,
    first: Boolean,
    last: Boolean,
    onOpen: (Target) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(
        topStart = if (first) HOME_CARD else 0.dp, topEnd = if (first) HOME_CARD else 0.dp,
        bottomStart = if (last) HOME_CARD else 0.dp, bottomEnd = if (last) HOME_CARD else 0.dp,
    )
    val source = listOfNotNull(
        item.machineLabel.takeIf { showHost },
        item.spaceLabel.takeIf { showSpace },
    ).joinToString(" · ").ifEmpty { null }
    Column(
        modifier.padding(start = 16.dp, end = 16.dp, bottom = if (last) 4.dp else 0.dp)
            .fillMaxWidth().clip(shape).background(Rex.surface),
    ) {
        if (!first) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp, end = 14.dp))
        WindowRow(
            item.window, item.metas, live = !item.stale, closing = false,
            showPath = showPath, extraSource = source,
            modifier = Modifier.clickable { onOpen(item.window.listTarget(item.hostId, item.sessionId, item.metas)) },
        )
    }
}

@Composable
private fun QuietAgentsCard(watchOnly: Boolean, onLaunch: () -> Unit, onShowAll: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth()
            .clip(RoundedCornerShape(HOME_CARD)).background(Rex.surface).padding(18.dp),
    ) {
        Text("All quiet", color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            if (watchOnly) "No agents are working, waiting, or finished right now." else "No active terminals or agents right now.",
            color = Rex.textDim, fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onLaunch) { Text("Start new agent", color = Rex.accent) }
            if (watchOnly) TextButton(onClick = onShowAll) { Text("Show all terminals", color = Rex.textDim) }
        }
    }
}
