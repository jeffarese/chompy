package com.jeffarese.rexmobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.PaneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One tab in the overview: what it opens, and what its card says. */
internal data class OverviewTab(
    val target: Target,
    val title: String,
    val program: String,
    val group: BoardGroup?,
    val unseen: Boolean,
    val panes: Int,
)

/** One session's tabs: a page of the overview. */
internal data class OverviewPage(
    val hostId: String,
    val hostLabel: String,
    val icon: String?,
    val online: Boolean,
    val sessionId: String,
    val label: String,
    val tabs: List<OverviewTab>,
) {
    val key get() = "$hostId/$sessionId"
}

/** Every session with tabs, host by host in Home's order. The tab [current] is in opens the pane on show, not the one its desktop has focused. */
internal fun overviewPages(hosts: List<Pair<HostConfig, HostState>>, current: Target? = null): List<OverviewPage> = hosts.flatMap { (host, state) ->
    state.sessions.mapNotNull { session ->
        val view = state.views[session.sessionId] ?: return@mapNotNull null
        val tabs = view.windows.orEmpty().filter { it.terminalBlocks.isNotEmpty() }.map { w ->
            val here = current?.takeIf { it.hostId == host.id && it.sessionId == session.sessionId && it.windowId == w.windowId }
            val target = here ?: w.listTarget(host.id, session.sessionId, state.blocks)
            val meta = target.blockId?.let { state.blocks[it] }
            OverviewTab(
                target, windowTitle(w, meta), programOf(meta), overviewGroup(meta),
                unseen = w.blocks.any { state.blocks[it.blockId]?.unseen == true }, panes = w.terminalBlocks.size,
            )
        }
        if (tabs.isEmpty()) null
        else OverviewPage(
            host.id, host.label, host.icon, state.status == ConnStatus.ONLINE, session.sessionId,
            (view.label ?: session.label).ifBlank { "Session" }, tabs,
        )
    }
}

private fun overviewGroup(meta: BlockMeta?): BoardGroup? = when (meta?.status?.state) {
    "blocked" -> BoardGroup.NEEDS_YOU
    "error" -> BoardGroup.FAILED
    "working" -> BoardGroup.WORKING
    else -> null
}

/** Cards side by side on a page: large while there are few, and small enough to see them all when there are many. */
internal fun overviewColumns(tabs: Int, wide: Boolean): Int = when {
    tabs <= 1 -> 1
    tabs <= 4 -> 2
    else -> if (wide) 4 else 3
}

/**
 * Every tab as a picture, a session to a page. It opens out of the terminal on show, which shrinks into its card
 * while the rest come in around it, and a tapped card grows back into the terminal.
 *
 * @param terminal where the terminal is in this overlay, read as it draws.
 * @param loaded whether the terminal on show has its screen: until then a card that grew into it stays over it.
 * @param onAdd opens a new tab in a session.
 * @param onOpen goes to a tab. One in the same session is switched to first, so its card grows into its own screen;
 *   any other opens once its card has grown to the terminal's place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TabOverview(
    pages: List<OverviewPage>,
    current: Target,
    thumbs: PaneThumbs,
    aspect: Float,
    terminal: () -> Rect?,
    loaded: Boolean,
    adding: Boolean,
    onAdd: (OverviewPage) -> Unit,
    onOpen: (Target) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberViewHaptics()
    val progress = remember { Animatable(0f) }
    val start = remember { pages.indexOfFirst { it.hostId == current.hostId && it.sessionId == current.sessionId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { pages.size }
    val page = pages.getOrNull(pager.currentPage)
    // Where each card is on its page, before the whole is scaled: the terminal shrinks into, or grows out of, one of them.
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cards = remember { HashMap<Target, LayoutCoordinates>() }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    var leaving by remember { mutableStateOf(false) }
    // Going to another session's terminal, which replaces the one underneath: that one shouldn't show on the way.
    var elsewhere by remember { mutableStateOf(false) }
    val here by rememberUpdatedState(loaded)
    val shown = remember { Animatable(1f) }

    fun rectOf(target: Target): Rect? {
        val r = root?.takeIf { it.isAttached } ?: return null
        val c = cards[target]?.takeIf { it.isAttached } ?: return null
        return r.localBoundingBoxOf(c, clipBounds = false)
    }
    /** Grow [target]'s card, or fade if it isn't on the page on show, and then leave. */
    fun leave(target: Target?, then: () -> Unit) {
        if (leaving) return
        leaving = true
        anchor = target?.takeIf { t -> page?.tabs?.any { it.target == t } == true }?.let(::rectOf)
        scope.launch {
            progress.animateTo(0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f))
            if (!elsewhere && !here) {
                withTimeoutOrNull(HOLD_MS) { snapshotFlow { here }.first { it } }
                shown.animateTo(0f, tween(140))
            }
            then()
        }
    }
    val ready = anchor != null
    LaunchedEffect(ready) { if (!leaving) progress.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 320f)) }
    LaunchedEffect(pager.settledPage, pages) {
        // The page on show first, then the ones a swipe away.
        for (i in listOf(pager.settledPage, pager.settledPage + 1, pager.settledPage - 1)) {
            pages.getOrNull(i)?.tabs?.forEach { tab -> launch { thumbs.load(tab.target) } }
        }
    }
    BackHandler { leave(current, onDismiss) }

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.testTag("overview").semantics { paneTitle = "All tabs" }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = if (elsewhere) 1f else progress.value.coerceIn(0f, 1f) }.background(Rex.bg)
                // Taps between the cards go back, and none reach the terminal underneath.
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close") { leave(current, onDismiss) },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val card = anchor
                val place = terminal()
                val p = progress.value
                if (card == null || place == null || card.width <= 0f) {
                    alpha = p.coerceIn(0f, 1f)
                    return@graphicsLayer
                }
                val s = lerp(place.width / card.width, 1f, p)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = s
                scaleY = s
                translationX = lerp(place.left, card.left, p) - card.left * s
                translationY = lerp(place.top, card.top, p) - card.top * s
            },
        ) {
            Box(Modifier.fillMaxSize().onGloballyPositioned { root = it }) {
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { pages.getOrNull(it)?.key ?: it }) { i ->
                    pages.getOrNull(i)?.let { p ->
                        OverviewCards(
                            p, current, aspect, thumbs, progress = { progress.value.coerceIn(0f, 1f) },
                            onPlaced = { target, at ->
                                cards[target] = at
                                if (anchor == null && target == current && !leaving) anchor = rectOf(target)
                            },
                            onOpen = { target ->
                                haptics.keyTap()
                                when {
                                    target == current -> leave(target, onDismiss)
                                    target.hostId == current.hostId && target.sessionId == current.sessionId -> {
                                        onOpen(target)
                                        leave(target, onDismiss)
                                    }
                                    else -> {
                                        elsewhere = true
                                        leave(target) { onOpen(target) }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (progress.value * 1.6f - 0.6f).coerceIn(0f, 1f) }) {
            RoundButton(Icons.Outlined.Close, "Close the overview", Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 12.dp, top = 6.dp)) {
                leave(current, onDismiss)
            }
            if (page != null) {
                RoundButton(
                    Icons.Outlined.Add, "New tab in ${page.label}", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 12.dp, top = 6.dp),
                    enabled = page.online && !adding, busy = adding,
                ) { onAdd(page) }
                OverviewFooter(
                    pages, pager.currentPage, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
                    onHost = { host -> scope.launch { pager.animateScrollToPage(pages.indexOfFirst { it.hostId == host }.coerceAtLeast(0)) } },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OverviewCards(
    page: OverviewPage,
    current: Target,
    aspect: Float,
    thumbs: PaneThumbs,
    progress: () -> Float,
    onPlaced: (Target, LayoutCoordinates) -> Unit,
    onOpen: (Target) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(top = 60.dp, bottom = 118.dp), contentAlignment = Alignment.Center) {
        val columns = overviewColumns(page.tabs.size, wide = maxWidth > 600.dp)
        val gap = if (columns > 2) 14.dp else 18.dp
        // A lone tab, or a landscape screen, is held back by the height rather than running off it.
        val tallest = (maxHeight - 48.dp).coerceAtLeast(80.dp) * (if (columns == 1) 0.86f else 1f)
        val each = minOf((maxWidth - 36.dp - gap * (columns - 1)) / columns, tallest * aspect).coerceAtLeast(64.dp)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            page.tabs.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { tab ->
                        OverviewCard(
                            tab, isCurrent = tab.target == current, aspect, tab.target.blockId?.let { thumbs[PaneId(tab.target.hostId, it)] },
                            progress, Modifier.width(each), onPlaced = { onPlaced(tab.target, it) }, onOpen = { onOpen(tab.target) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewCard(
    tab: OverviewTab,
    isCurrent: Boolean,
    aspect: Float,
    picture: ImageBitmap?,
    progress: () -> Float,
    modifier: Modifier,
    onPlaced: (LayoutCoordinates) -> Unit,
    onOpen: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val state = listOfNotNull(tab.group?.label, "new".takeIf { tab.unseen }, "${tab.panes} panes".takeIf { tab.panes > 1 }).joinToString(", ")
    Column(
        modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) {
                selected = isCurrent
                if (state.isNotEmpty()) stateDescription = state
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The ring stands off the card, so it reads as around the tab rather than part of its screen.
        // Ring and name belong to the overview: they go as the card becomes the terminal.
        Box(
            Modifier.drawBehind {
                if (isCurrent) drawRoundRect(
                    Rex.accent, Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                    CornerRadius(19.dp.toPx()), Stroke(2.dp.toPx()), alpha = progress(),
                )
            }.padding(4.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(aspect).onGloballyPositioned(onPlaced).clip(shape).background(Rex.surface)
                    .border(0.5.dp, Rex.divider, shape),
                contentAlignment = Alignment.Center,
            ) {
                if (picture != null) Image(picture, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.FillWidth)
                else ProgramIcon(tab.program, 34.dp)
            }
        }
        Row(Modifier.graphicsLayer { alpha = progress() }.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                ProgramIcon(tab.program, 20.dp)
                val dot = tab.group?.color() ?: Rex.unseen.takeIf { tab.unseen }
                if (dot != null) Box(
                    Modifier.align(Alignment.TopEnd).graphicsLayer { translationX = 3.dp.toPx(); translationY = -3.dp.toPx() }
                        .size(9.dp).clip(CircleShape).background(Rex.bg).padding(1.5.dp).clip(CircleShape).background(dot),
                )
            }
            Spacer(Modifier.width(7.dp))
            Text(
                tab.title, color = if (isCurrent) Rex.text else Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** Which host and session the page is, a menu to jump to another host, and how far along the sessions are. */
@Composable
private fun OverviewFooter(pages: List<OverviewPage>, index: Int, modifier: Modifier, onHost: (String) -> Unit) {
    val page = pages.getOrNull(index) ?: return
    val hosts = remember(pages) { pages.distinctBy { it.hostId } }
    var menu by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Row(
                Modifier.heightIn(min = 40.dp).clip(CircleShape).background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, CircleShape)
                    .clickable(enabled = hosts.size > 1, onClickLabel = "Switch host", role = Role.Button) { menu = true }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(hostIcon(page.icon), null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    page.hostLabel, color = Rex.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp),
                )
                if (hosts.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Outlined.UnfoldMore, null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
                }
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                hosts.forEach { h ->
                    DropdownMenuItem(
                        text = { Text(h.hostLabel) },
                        leadingIcon = { Icon(hostIcon(h.icon), null, tint = Rex.textDim) },
                        trailingIcon = { if (h.hostId == page.hostId) Icon(Icons.Outlined.Check, "On show", tint = Rex.accent) },
                        onClick = { menu = false; onHost(h.hostId) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            page.label, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 32.dp).semantics { heading() },
        )
        Spacer(Modifier.height(10.dp))
        if (pages.size in 2..MAX_DOTS) {
            Row(
                Modifier.semantics { contentDescription = "Session ${index + 1} of ${pages.size}" },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pages.indices.forEach { Box(Modifier.size(7.dp).clip(CircleShape).background(if (it == index) Rex.text else Rex.text.copy(alpha = 0.25f))) }
            }
        } else if (pages.size > MAX_DOTS) Text("${index + 1} of ${pages.size}", color = Rex.textDim, fontSize = 12.sp)
    }
}

/** How long a card stands in for a terminal whose screen is slow to come, before that says so itself. */
private const val HOLD_MS = 1_500L

/** More sessions than this are counted: a row of so many dots says nothing. */
private const val MAX_DOTS = 12

internal fun hostIcon(icon: String?): ImageVector =
    if (icon == "desktop" || icon == "studio") Icons.Outlined.Computer else Icons.Outlined.Laptop

/** A button on its own disc, for a bar with nothing behind it. */
@Composable
internal fun RoundButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(44.dp).clip(CircleShape).background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        else Icon(icon, description, tint = if (enabled) Rex.text else Rex.textFaint, modifier = Modifier.size(21.dp))
    }
}
