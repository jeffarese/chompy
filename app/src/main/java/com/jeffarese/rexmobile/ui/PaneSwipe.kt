package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.rex.WindowView
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What letting go of a sideways drag on the terminal does. */
internal enum class SwipeEnd { STAY, PREVIOUS, NEXT, ADD }

/** What lies either side of the terminal on show: its neighbours, and whether pulling past the last makes a new one. */
internal data class SwipeRoom(val previous: Boolean, val next: Boolean, val add: Boolean)

/** How much of the width a drag crosses to move on; a flick needs less. */
private const val MOVE_AT = 0.3f

/** A new pane takes a longer pull than a move, and a flick never makes one: it starts a shell on the other machine. */
private const val ADD_AT = 0.42f

/** Pulled past the last, the terminal follows at this share of the finger, and with nothing there at all at less. */
private const val ADD_DRAG = 0.5f
private const val WALL_DRAG = 0.18f

/** How far the terminal moves for a finger that has moved [dx]. */
internal fun swipeOffset(dx: Float, room: SwipeRoom): Float = when {
    dx > 0 -> if (room.previous) dx else dx * WALL_DRAG
    room.next -> dx
    room.add -> dx * ADD_DRAG
    else -> dx * WALL_DRAG
}

/** Whether a finger [dx] along has pulled far enough past the last pane for letting go to add one. */
internal fun addArmed(dx: Float, width: Float, room: SwipeRoom): Boolean = room.add && !room.next && width > 0 && -dx >= width * ADD_AT

internal fun swipeEnd(dx: Float, velocity: Float, width: Float, flick: Float, room: SwipeRoom): SwipeEnd {
    if (width <= 0) return SwipeEnd.STAY
    // A flick back the other way calls the move off, however far the finger had got.
    val toNext = (-dx >= width * MOVE_AT && velocity < flick) || (dx < 0 && velocity <= -flick)
    val toPrevious = (dx >= width * MOVE_AT && velocity > -flick) || (dx > 0 && velocity >= flick)
    return when {
        toPrevious && room.previous -> SwipeEnd.PREVIOUS
        toNext && room.next -> SwipeEnd.NEXT
        addArmed(dx, width, room) && velocity < flick -> SwipeEnd.ADD
        else -> SwipeEnd.STAY
    }
}

/**
 * What a swipe to either side of [blockId] opens. The panes of its tab come first, in the order the desktop lays them
 * out. Where tabs can't be split a tab is mostly one pane, so the swipe goes on to the tabs either side.
 */
internal fun swipeNeighbours(hostId: String, sessionId: String, windows: List<WindowView>, windowId: String, blockId: String?, splits: Boolean): Pair<Target?, Target?> {
    val at = windows.indexOfFirst { it.windowId == windowId }
    val panes = windows.getOrNull(at)?.panes().orEmpty()
    val pane = panes.indexOf(blockId)
    if (at < 0 || pane < 0) return null to null
    fun pane(i: Int) = panes.getOrNull(i)?.let { Target(hostId, sessionId, windowId, it) }
    fun tab(i: Int, block: (WindowView) -> String?) =
        windows.getOrNull(i)?.takeIf { !splits }?.let { w -> block(w)?.let { Target(hostId, sessionId, w.windowId, it) } }
    return (pane(pane - 1) ?: tab(at - 1) { w -> w.panes().lastOrNull() }) to
        (pane(pane + 1) ?: tab(at + 1) { w -> w.panes().firstOrNull() })
}

/** The tab's terminals in the order its layout has them, then any it leaves out. */
private fun WindowView.panes(): List<String> {
    val open = terminalBlocks.map { it.blockId }
    return (placedBlocks.map { it.first }.filter { it in open } + open).distinct()
}

/** Follows a finger dragging the terminal sideways, then slides to a neighbour, asks for a new pane, or springs back. */
@Stable
internal class PaneSwipe(private val scope: CoroutineScope, private val haptics: ViewHaptics) {
    var room = SwipeRoom(previous = false, next = false, add = false)
    var width = 0f
    var flick = 0f
    var onMove: (SwipeEnd) -> Unit = {}

    private val slide = Animatable(0f)
    private var held by mutableStateOf(false)
    private var finger by mutableFloatStateOf(0f)
    private var job: Job? = null

    /** Letting go now adds a pane. */
    var armed by mutableStateOf(false)
        private set

    /** Where the terminal is drawn, in pixels from its place. Read in a layer, so a drag redraws without recomposing. */
    val offset: Float get() = if (held) finger else slide.value

    /** The new pane's room is showing: pulled past the last pane, and not on the way to a neighbour. */
    val adding: Boolean get() = held && room.add && !room.next && finger < 0

    fun drag(dx: Float) {
        job?.cancel()
        held = true
        finger = swipeOffset(dx, room)
        val now = addArmed(dx, width, room)
        if (now != armed) {
            armed = now
            if (now) haptics.confirm() else haptics.keyTap()
        }
    }

    fun end(dx: Float, velocity: Float, cancelled: Boolean) {
        val what = if (cancelled) SwipeEnd.STAY else swipeEnd(dx, velocity, width, flick, room)
        val from = finger
        armed = false
        job = scope.launch {
            slide.snapTo(from)
            held = false
            finger = 0f
            if (what == SwipeEnd.NEXT || what == SwipeEnd.PREVIOUS) {
                val side = if (what == SwipeEnd.NEXT) -1 else 1
                val left = (1 - abs(from) / width).coerceIn(0.2f, 1f)
                slide.animateTo(side * width, tween((OUT_MS * left).toInt(), easing = FastOutLinearInEasing))
                haptics.keyTap()
                onMove(what)
                // The neighbour comes in from where the finger was pulling it.
                slide.snapTo(-side * width * IN_FROM)
            } else if (what == SwipeEnd.ADD) onMove(what)
            slide.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    private companion object {
        const val OUT_MS = 170
        const val IN_FROM = 0.35f
    }
}

/** The room a pull past the last pane opens at the right, with a "+" that fills once letting go adds [label]. */
@Composable
internal fun AddPaneHint(swipe: PaneSwipe, label: String, modifier: Modifier = Modifier) {
    if (!swipe.adding) return
    val density = LocalDensity.current
    val fill by animateColorAsState(if (swipe.armed) Rex.accent else Rex.surfaceHigh, tween(140), label = "add")
    val size by animateFloatAsState(if (swipe.armed) 1f else 0.82f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "pop")
    Box(
        modifier.fillMaxHeight().width(with(density) { (-swipe.offset).toDp() }).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                // Its own size from the start, coming in as the room opens, rather than squeezed into it.
                Modifier.requiredSize(44.dp).graphicsLayer {
                    scaleX = size
                    scaleY = size
                    alpha = (-swipe.offset / 56.dp.toPx()).coerceIn(0f, 1f)
                }.clip(CircleShape).background(fill)
                    .border(0.5.dp, Rex.divider, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Add, null, tint = if (swipe.armed) Rex.onAccent else Rex.textDim, modifier = Modifier.size(22.dp)) }
            // Only once there is room for it.
            if (-swipe.offset > with(density) { 72.dp.toPx() }) {
                Text(label, color = if (swipe.armed) Rex.text else Rex.textDim, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** The tab's panes as the desktop lays them out, [selected] filled in. */
@Composable
internal fun PaneMap(placed: List<Pair<String, List<Double>>>, selected: String?, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, height)) {
        val gap = 2.dp.toPx()
        val corner = CornerRadius(3.dp.toPx())
        placed.forEach { (id, r) ->
            val at = Offset(r[0].toFloat() * size.width + gap / 2, r[1].toFloat() * size.height + gap / 2)
            val box = Size(r[2].toFloat() * size.width - gap, r[3].toFloat() * size.height - gap)
            drawRoundRect(if (id == selected) Rex.accent else Rex.surfaceHigh, at, box, corner)
            if (id != selected) drawRoundRect(Rex.divider, at, box, corner, style = Stroke(1f))
        }
    }
}

/** Shows where on the desktop's layout the pane just moved to is, for a moment, while the strip that says so is away. */
@Composable
internal fun PaneMapFlash(placed: List<Pair<String, List<Double>>>, selected: String?, window: String?, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    // The first pane on show was opened from somewhere that said which it is.
    val last = remember { arrayOf(window, selected) }
    LaunchedEffect(window, selected, placed.size) {
        val moved = last[0] == window && last[1] != selected
        last[0] = window
        last[1] = selected
        if (!moved || placed.size < 2) return@LaunchedEffect
        shown = true
        try {
            delay(MAP_MS)
        } finally {
            shown = false
        }
    }
    AnimatedVisibility(shown, enter = fadeIn(tween(120)), exit = fadeOut(tween(260)), modifier = modifier) {
        val shape = RoundedCornerShape(10.dp)
        PaneMap(
            placed, selected, 72.dp, 46.dp,
            Modifier.shadow(8.dp, shape).clip(shape).background(Rex.surface).border(0.5.dp, Rex.divider, shape).padding(4.dp),
        )
    }
}

private const val MAP_MS = 1_500L
