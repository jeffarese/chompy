package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.model.JoystickSettings
import kotlinx.coroutines.delay
import kotlin.math.abs

// Distances are relative to touch-down, measured in units of the activation threshold.
// Keep the existing axis near diagonals and stop when the thumb returns to centre.
internal fun stickDirection(x: Float, y: Float, previous: String?): String? {
    val dx = abs(x)
    val dy = abs(y)
    if (maxOf(dx, dy) < if (previous == null) 1f else 0.55f) return null
    val horizontal = when (previous) {
        "←", "→" -> dx * 1.35f >= dy
        "↑", "↓" -> dx > dy * 1.35f
        else -> dx > dy
    }
    return if (horizontal) (if (x > 0) "→" else "←") else (if (y > 0) "↓" else "↑")
}

@Composable
internal fun EinkJoystick(
    modifier: Modifier,
    controls: TerminalControls,
    settings: JoystickSettings,
    enabled: Boolean,
    expanded: Boolean,
    onTap: () -> Unit,
    onArrow: (String) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val send by rememberUpdatedState(onArrow)
    var direction by remember { mutableStateOf<String?>(null) }
    val currentEnabled by rememberUpdatedState(enabled)
    LaunchedEffect(direction, controls, settings, enabled) {
        val arrow = direction ?: return@LaunchedEffect
        if (!enabled) return@LaunchedEffect
        val interval = if (arrow == "↑" || arrow == "↓") settings.verticalMs else settings.horizontalMs
        delay(settings.delayMs.toLong())
        while (currentEnabled && arrow == direction) {
            send(arrow)
            delay(interval.toLong())
        }
    }
    Box(
        modifier.height(48.dp).semantics {
            role = Role.Button
            contentDescription = "四向搖桿"
            toggleableState = ToggleableState(expanded)
            if (!enabled) disabled()
            onClick("展開或收起方向鍵") { if (enabled) tap(); enabled }
        }.pointerInput(controls, settings, enabled) {
            if (!enabled) return@pointerInput
            val threshold = 10.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var moved = false
                try {
                    while (currentEnabled) {
                        val change = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        change.consume() // Don't let vertical motion resize the composer.
                        if (!change.pressed && moved) break
                        val delta = (change.position - down.position) / threshold
                        val next = stickDirection(delta.x, delta.y, direction)
                        if (next != direction) {
                            direction = next
                            if (next != null) {
                                moved = true
                                send(next)
                            }
                        }
                        if (!change.pressed) {
                            if (!moved) tap()
                            break
                        }
                    }
                } finally {
                    direction = null
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (enabled) Rex.text else Rex.textFaint
        val paper = Rex.surface
        Canvas(Modifier.size(40.dp)) {
            val unit = size.minDimension / 40f
            val width = 1.7f * unit
            drawCircle(ink, 19 * unit, style = Stroke(width))
            if (expanded) drawCircle(ink, 18 * unit)
            val color = if (expanded) paper else ink
            val angles = listOf("↑", "→", "↓", "←")
            for ((i, arrow) in angles.withIndex()) rotate(i * 90f) {
                val tip = center + Offset(0f, -14f * unit)
                for (dx in listOf(-3.5f, 3.5f)) {
                    drawLine(color, tip, tip + Offset(dx, 3.5f) * unit, width, StrokeCap.Round)
                }
                if (direction == arrow) drawCircle(color, 5f * unit, center - Offset(0f, 6f * unit))
            }
            if (direction == null) drawCircle(color, 5f * unit)
        }
    }
}
