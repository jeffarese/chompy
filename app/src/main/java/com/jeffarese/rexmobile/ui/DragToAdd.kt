package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What letting go of the dragged "+" makes. */
internal sealed interface Drop {
    data class Tab(val hostId: String, val sessionId: String, val session: String) : Drop
    data class Session(val hostId: String, val host: String) : Drop
    data object Cancel : Drop
}

/** A place on screen the "+" can be dropped on. [frame] is another place to outline for it, as a session's header does its tabs. */
internal data class DropSpot(val id: String, val drop: Drop, val rect: Rect, val frame: String? = null)

/**
 * The spot a finger at height [y] is over. The rows span the screen, so only the height counts, and the gaps between
 * them belong to the nearer one, [reach] at most: passing from one to the next shouldn't flicker.
 */
internal fun spotAt(y: Float, spots: List<DropSpot>, reach: Float): DropSpot? =
    spots.firstOrNull { y >= it.rect.top && y < it.rect.bottom }
        ?: spots.minByOrNull { distance(y, it.rect) }?.takeIf { distance(y, it.rect) <= reach }

private fun distance(y: Float, r: Rect) = maxOf(r.top - y, y - r.bottom, 0f)

/**
 * How fast the list scrolls, as a share of full speed, for a finger at [y]: up near [top], down near [bottom], faster
 * the closer it gets, over [zone] pixels.
 */
internal fun edgeScroll(y: Float, top: Float, bottom: Float, zone: Float): Float = when {
    zone <= 0 -> 0f
    y < top + zone -> -((top + zone - y) / zone).coerceIn(0f, 1f)
    y > bottom - zone -> ((y - (bottom - zone)) / zone).coerceIn(0f, 1f)
    else -> 0f
}

/** The "+" dragged out of Home's bar onto a session, which gets a new tab. A tap on it still opens the launcher. */
@Stable
internal class DragToAdd {
    private class Spot(val drop: Drop, val frame: String?, val inBar: Boolean, var at: LayoutCoordinates? = null)

    private val spots = LinkedHashMap<String, Spot>()

    /** What everything here is measured in: Home's whole area. */
    var root: LayoutCoordinates? = null
    var bar: LayoutCoordinates? = null

    /** Where the finger is, or null while nothing is dragged. */
    var finger by mutableStateOf<Offset?>(null)
        private set
    var over by mutableStateOf<Drop?>(null)
        private set

    /** The box to outline for [over], if it is in the list. */
    var frame by mutableStateOf<Rect?>(null)
        private set

    /** The finger has been above the bar's edge of the list, so being there again means scrolling, not just setting off. */
    private var setOff = false

    /** The finger has left the "+", which it starts on, so being over it means calling the drag off. */
    private var left = false
    val active get() = finger != null

    fun put(id: String, drop: Drop, frame: String?, inBar: Boolean, at: LayoutCoordinates) {
        val spot = spots[id]?.takeIf { it.drop == drop && it.frame == frame } ?: Spot(drop, frame, inBar).also { spots[id] = it }
        spot.at = at
    }

    fun remove(id: String) {
        spots.remove(id)
    }

    fun move(button: LayoutCoordinates, at: Offset, reach: Float) {
        val r = root?.takeIf { it.isAttached } ?: return
        if (button.isAttached) finger = r.localPositionOf(button, at)
        look(reach)
    }

    /** Works out again what the finger is over, as when the list scrolled under it. */
    fun look(reach: Float) {
        val p = finger ?: return
        val inBar = rects(inBar = true).firstOrNull { it.rect.inflate(reach).contains(p) }
        if (inBar?.drop != Drop.Cancel) left = true
        if (inBar != null) return set(inBar.drop.takeIf { left }, null)
        if (p.y >= barTop()) return set(null, null)
        val rows = rects(inBar = false)
        val spot = spotAt(p.y, rows, reach)
        set(spot?.drop, spot?.let { s -> s.frame?.let { f -> rows.firstOrNull { it.id == f }?.rect } ?: s.rect })
    }

    /** Ends the drag and gives what it was dropped on. */
    fun end(): Drop? {
        val what = over
        finger = null
        over = null
        frame = null
        setOff = false
        left = false
        return what.takeIf { it != Drop.Cancel }
    }

    fun scroll(top: Float, zone: Float): Float {
        val p = finger ?: return 0f
        val bottom = barTop()
        if (p.y < bottom - zone) setOff = true
        return if (setOff && p.y < bottom) edgeScroll(p.y, top, bottom, zone) else 0f
    }

    private fun set(drop: Drop?, rect: Rect?) {
        over = drop
        frame = rect
    }

    private fun barTop(): Float = rectOf(bar)?.top ?: Float.MAX_VALUE

    private fun rects(inBar: Boolean) = spots.mapNotNull { (id, s) ->
        if (s.inBar != inBar) null else rectOf(s.at)?.takeIf { it.height > 0 }?.let { DropSpot(id, s.drop, it, s.frame) }
    }

    private fun rectOf(at: LayoutCoordinates?): Rect? {
        val r = root?.takeIf { it.isAttached } ?: return null
        return at?.takeIf { it.isAttached }?.let { r.localBoundingBoxOf(it, clipBounds = false) }
    }
}

/** Makes this a place to drop the "+" on. With a null [drop] it isn't one, as while its host is away. */
@Composable
internal fun Modifier.dropSpot(drag: DragToAdd, id: String, drop: Drop?, frame: String? = null, inBar: Boolean = false): Modifier {
    DisposableEffect(drag, id, drop) { onDispose { drag.remove(id) } }
    return if (drop == null) this else onGloballyPositioned { drag.put(id, drop, frame, inBar, it) }
}

/** The "+" itself: dragged, it goes with the finger. [onDrop] gets what it was let go on, if anything. */
@Composable
internal fun Modifier.dragsToAdd(drag: DragToAdd, onDrop: (Drop) -> Unit): Modifier {
    val button = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val drop by rememberUpdatedState(onDrop)
    return onGloballyPositioned { button[0] = it }.pointerInput(drag) {
        val reach = 12.dp.toPx()
        detectDragGestures(
            onDragStart = { at -> button[0]?.let { drag.move(it, at, reach) } },
            onDrag = { change, _ ->
                change.consume()
                button[0]?.let { drag.move(it, change.position, reach) }
            },
            onDragEnd = { drag.end()?.let { drop(it) } },
            onDragCancel = { drag.end() },
        )
    }
}

/** Scrolls [list] while the "+" is held near either end of it, and taps the finger as it passes from one place to the next. */
@Composable
internal fun DragToAddEffects(drag: DragToAdd, list: LazyListState, top: Float) {
    val haptics = rememberViewHaptics()
    val density = LocalDensity.current
    LaunchedEffect(drag.over) { if (drag.over != null) haptics.keyTap() }
    LaunchedEffect(drag.active) {
        if (!drag.active) return@LaunchedEffect
        val zone = with(density) { 96.dp.toPx() }
        val full = with(density) { 900.dp.toPx() }
        val reach = with(density) { 12.dp.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val speed = drag.scroll(top, zone)
            if (speed != 0f) {
                list.scrollBy(speed * full * (now - last) / 1e9f)
                drag.look(reach)
            }
            last = now
        }
    }
}

/**
 * What the drag shows over Home: an outline round where the "+" would land, which slides from one session to the next,
 * with a small plus where the new tab goes, and the "+" under the finger, which steps back while there is an outline.
 */
@Composable
internal fun DragToAddLayer(drag: DragToAdd) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().onGloballyPositioned { drag.root = it }.clearAndSetSemantics {}) {
        val frame = drag.frame
        val shown by animateFloatAsState(if (frame != null) 1f else 0f, tween(if (frame != null) 90 else 140), label = "outline")
        // Where it belongs, and how far from there it still is: apart, so that it stays on its rows as the list scrolls.
        var place by remember { mutableStateOf(Rect.Zero) }
        var away by remember { mutableStateOf(Rect.Zero) }
        val slide = remember { Animatable(0f) }
        LaunchedEffect(drag) {
            var last: Drop? = null
            snapshotFlow { drag.over to drag.frame }.collect { (drop, to) ->
                if (to == null) return@collect
                if (drop != last) {
                    // One that wasn't showing appears in place; one that was slides over.
                    val from = if (shown < 0.05f) to else place.plus(away, slide.value)
                    slide.snapTo(1f)
                    away = from.plus(to, -1f)
                    launch { slide.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 900f)) }
                    last = drop
                }
                place = to
            }
        }
        if (shown > 0f && place.height > 0f) {
            val r = place.plus(away, slide.value)
            val shape = RoundedCornerShape(HOME_CARD)
            Box(
                Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                    .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                    .graphicsLayer { alpha = shown }.clip(shape).background(Rex.accent.copy(alpha = 0.14f)).border(1.5.dp, Rex.accent, shape),
            )
            Box(
                Modifier.offset { IntOffset((r.right - 40.dp.toPx()).roundToInt(), (r.bottom - minOf(40.dp.toPx(), r.height / 2 + 14.dp.toPx())).roundToInt()) }
                    .size(28.dp).graphicsLayer { alpha = shown; scaleX = 0.6f + 0.4f * shown; scaleY = scaleX }
                    .clip(CircleShape).background(Rex.accent),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Add, null, tint = Rex.onAccent, modifier = Modifier.size(18.dp)) }
        }
        val finger = drag.finger
        val size by animateFloatAsState(
            when {
                drag.over == null -> 1f
                frame != null -> 0.6f
                // Over one of the bar's own buttons, which light up under it.
                else -> 0f
            }, spring(0.8f, Spring.StiffnessMedium), label = "bubble",
        )
        if (finger != null) Box(
            // A little above the finger, which would cover it.
            Modifier.offset { IntOffset((finger.x - 28.dp.toPx()).roundToInt(), (finger.y - 56.dp.toPx()).roundToInt()) }
                .size(56.dp).graphicsLayer { scaleX = size; scaleY = size }
                .shadow(12.dp, CircleShape).clip(CircleShape).background(Rex.text),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, null, tint = Rex.bg, modifier = Modifier.size(26.dp)) }
    }
}

/** Each side moved by [by]'s, [times] over. */
private fun Rect.plus(by: Rect, times: Float) =
    Rect(left + by.left * times, top + by.top * times, right + by.right * times, bottom + by.bottom * times)
