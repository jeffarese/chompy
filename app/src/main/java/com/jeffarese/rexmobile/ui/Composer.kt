package com.jeffarese.rexmobile.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The message box. Send pastes the text and presses Enter; with nothing typed it presses Enter,
 * or stops the program while it [working].
 *
 * While [menuOpen] (a menu is on screen), Send with text typed does nothing: the menu would ignore
 * the paste and the Enter would pick its highlighted option. The empty box's Enter still works.
 *
 * Unless [enabled], as while the screen isn't known to be current, Send does nothing and the text
 * stays in the box: what it sends could land on a menu that turned up meanwhile, or be lost.
 *
 * A character typed while the key bar's ctrl or alt is armed goes straight to the terminal as
 * that key, the way it would on a desktop, instead of landing in the box.
 *
 * For a [shell] the keyboard leaves case and spelling alone, as commands aren't sentences.
 *
 * [leading] goes before the box, such as the button that attaches photos and files.
 *
 * [rise] opens it from a pill into a card with room to write, 0 to 1: the text on top, and what attaches and sends under
 * it. [onRise] asks for the one or the other, from the pill's corner button, the card's handle or a drag down on it.
 * Null leaves it a pill.
 *
 * With [onImages], an image the keyboard inserts, such as one from its clipboard, or one pasted from
 * the box's own menu, is handed over to be sent, rather than refused. Only a text field kept in a
 * [TextFieldState] takes images, so the box keeps one and stays in step with [value] both ways.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun Composer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    hint: String,
    working: Boolean,
    controls: TerminalControls,
    onSend: (String) -> Unit,
    menuOpen: Boolean = false,
    enabled: Boolean = true,
    shell: Boolean = false,
    focusRequester: FocusRequester? = null,
    leading: (@Composable () -> Unit)? = null,
    onImages: ((List<Uri>) -> Unit)? = null,
    rise: Float = 0f,
    onRise: ((Boolean) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val haptics = rememberViewHaptics()
    // Once Back has put the keyboard away, the box lets go of focus, so its cursor stops blinking.
    // The keyboard briefly hides when another view takes it over, so only a hide that lasts counts.
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    var focused by remember { mutableStateOf(false) }
    var imeSeen by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeVisible) imeSeen = true
        else if (imeSeen) {
            delay(IME_HIDE_SETTLE_MS)
            imeSeen = false
            if (focused) focusManager.clearFocus()
        }
    }
    // The box's own text, kept in step with [value]: what the caller sets shows, and what is typed goes back.
    val box = remember { TextFieldState(value.text, value.selection) }
    // What the box last told the caller. The caller handing that back is only the echo of typing, and
    // the box may already be a key further on, so only a value the caller set itself replaces the box.
    var reported by remember { mutableStateOf(TextFieldValue(value.text, value.selection)) }
    LaunchedEffect(value.text, value.selection) {
        if (value.text == reported.text && value.selection == reported.selection) return@LaunchedEffect
        reported = TextFieldValue(value.text, value.selection)
        if (box.text.toString() != value.text || box.selection != value.selection) {
            box.edit {
                replace(0, length, value.text)
                selection = value.selection
            }
        }
    }
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(box) {
        snapshotFlow { TextFieldValue(box.text.toString(), box.selection) }.collect { typed ->
            if (typed.text != latestValue.text || typed.selection != latestValue.selection) {
                reported = typed
                latestOnChange(typed)
            }
        }
    }
    // A character typed while the key bar's ctrl or alt is armed goes to the terminal, and the box stays as it was.
    val latestEnabled by rememberUpdatedState(enabled)
    val armedKeys = remember(controls) {
        InputTransformation {
            if (!controls.modifiers.armed || !latestEnabled) return@InputTransformation
            val before = TextFieldValue(originalText.toString(), originalSelection)
            val typed = insertedChar(before, TextFieldValue(asCharSequence().toString(), selection)) ?: return@InputTransformation
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            controls.type(uncapitalised(typed, before))
            revertAllChanges()
        }
    }
    val latestOnImages by rememberUpdatedState(onImages)
    val imageReceiver = if (onImages == null) null else remember {
        ReceiveContentListener { content ->
            if (!content.hasMediaType(MediaType.Image)) return@ReceiveContentListener content
            val images = mutableListOf<Uri>()
            val rest = content.consume { item -> item.uri?.also { images += it } != null }
            if (images.isNotEmpty()) latestOnImages?.invoke(images)
            rest
        }
    }
    val text = value.text
    val stop = text.isEmpty() && working
    val held = (text.isNotEmpty() && menuOpen) || !enabled
    val shape = RoundedCornerShape(22.dp)
    ComposerLayout(
        rise,
        leading = { leading?.invoke() },
        card = {
            Box(
                Modifier.shadow(14.dp * rise, shape).clip(shape).background(lerp(Rex.bg, Rex.surfaceHigh, rise)).border(0.5.dp, Rex.divider, shape)
                    // Over the terminal, it also keeps its touches: one that misses the text shouldn't reach the program.
                    .then(if (onRise != null && rise > 0f) Modifier.swipesVertically(onDown = { onRise(false) }) else Modifier),
            )
        },
        handle = {
            if (rise > 0f && onRise != null) Box(
                Modifier.graphicsLayer { alpha = rise }.clickable(onClickLabel = "Make the message box small", role = Role.Button) { onRise(false) }
                    .semantics { contentDescription = "Small message box" },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(34.dp, 4.dp).clip(CircleShape).background(Rex.textFaint)) }
        },
        field = {
            Box(
                Modifier.padding(start = 16.dp, end = if (onRise != null) lerp(40.dp, 16.dp, rise) else 16.dp, top = 11.dp, bottom = 11.dp),
                contentAlignment = if (rise > 0f) Alignment.TopStart else Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) Text(hint, color = Rex.textFaint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    state = box,
                    inputTransformation = armedKeys,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Rex.text, fontSize = 15.sp),
                    cursorBrush = SolidColor(Rex.accent),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = if (rise > 0f) 10 else 6),
                    keyboardOptions = KeyboardOptions(
                        capitalization = if (shell) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                        autoCorrectEnabled = !shell,
                        imeAction = ImeAction.Default,
                    ),
                    // The card's empty lines are the box's too, so a tap on them starts writing.
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp * rise)
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .then(if (imageReceiver != null) Modifier.contentReceiver(imageReceiver) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "Message" },
                )
            }
        },
        grow = {
            if (onRise != null && rise < 1f) Box(
                Modifier.graphicsLayer { alpha = 1f - rise }.clip(CircleShape).clickable(role = Role.Button) { onRise(true) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.OpenInFull, "Bigger message box", tint = Rex.textFaint, modifier = Modifier.size(15.dp)) }
        },
        send = {
            Box(
                Modifier.size(44.dp).alpha(if (held) 0.4f else 1f).clip(CircleShape)
                    .background(
                        when {
                            text.isNotEmpty() -> Rex.accent
                            stop -> Rex.text
                            else -> Rex.keyBg
                        },
                    )
                    .clickable(enabled = !held) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (stop) controls.interrupt() else onSend(text)
                    }
                    // Held, a tap sends nothing, and says so.
                    .pointerInput(held) { if (held) detectTapGestures { haptics.reject() } },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    stop -> Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(Rex.bg).semantics { contentDescription = "Stop" })
                    text.isEmpty() -> Icon(Icons.AutoMirrored.Outlined.KeyboardReturn, "Press Enter", tint = Rex.text, modifier = Modifier.size(20.dp))
                    else -> Icon(Icons.AutoMirrored.Outlined.Send, "Send", tint = Rex.onAccent, modifier = Modifier.size(20.dp))
                }
            }
        },
    )
}

/**
 * The message box's parts, from a pill between its two buttons ([rise] 0) to a card with the buttons in its bottom
 * corners (1). One layout for both, so the text field is the same one throughout, with its focus and its keyboard.
 */
@Composable
private fun ComposerLayout(
    rise: Float,
    leading: @Composable () -> Unit,
    card: @Composable () -> Unit,
    handle: @Composable () -> Unit,
    field: @Composable () -> Unit,
    grow: @Composable () -> Unit,
    send: @Composable () -> Unit,
) {
    Layout(contents = listOf(card, leading, field, handle, grow, send), Modifier.fillMaxWidth()) { parts, constraints ->
        val (cards, leads, fields, handles, grows) = parts
        val width = constraints.maxWidth
        val loose = Constraints()
        val lead = leads.firstOrNull()?.measure(loose)
        val button = parts[5].first().measure(loose)
        val margin = 8.dp.roundToPx()
        val inset = 5.dp.roundToPx()
        val tall = 44.dp.roundToPx()

        val pillLeft = if (lead != null) 2.dp.roundToPx() + lead.width else 10.dp.roundToPx()
        val sendLeft = width - 6.dp.roundToPx() - button.width
        val left = lerp(pillLeft, margin, rise)
        val right = lerp(sendLeft - 6.dp.roundToPx(), width - margin, rise)
        val text = fields.first().measure(Constraints(minWidth = right - left, maxWidth = right - left, minHeight = tall))
        // The handle's room above the text and the buttons' below it open as it rises.
        val above = (14.dp.toPx() * rise).roundToInt()
        val below = ((tall + inset) * rise).roundToInt()
        val height = above + text.height + below
        val back = cards.first().measure(Constraints.fixed(right - left, height))
        val grip = handles.firstOrNull()?.measure(Constraints.fixed(96.dp.roundToPx(), 22.dp.roundToPx()))
        val bigger = grows.firstOrNull()?.measure(Constraints.fixed(38.dp.roundToPx(), 38.dp.roundToPx()))
        layout(width, height + margin) {
            back.place(left, 0)
            text.place(left, above)
            grip?.place((width - grip.width) / 2, 0)
            val low = height - lerp(0, inset, rise)
            lead?.place(lerp(2.dp.roundToPx(), margin + inset, rise), low - lead.height)
            button.place(lerp(sendLeft, width - margin - inset - button.width, rise), low - button.height)
            bigger?.place(right - bigger.width - 3.dp.roundToPx(), above + text.height - tall + 3.dp.roundToPx())
        }
    }
}

/**
 * The controls over the message box, which with [rise] lifts off its place under them and up over the terminal. The
 * whole keeps its height, however tall the box gets up there: a terminal sized to the phone would otherwise be
 * resized, and its program redraw, each time it rose.
 */
@Composable
internal fun RisingComposer(rise: Float, bar: @Composable () -> Unit, composer: @Composable () -> Unit) {
    Layout(contents = listOf({ Column { bar() } }, composer), Modifier.fillMaxWidth()) { (bars, boxes), constraints ->
        // Within the room there is: what scrolls, such as the keypad's panel, can't be measured without a limit.
        val loose = constraints.copy(minHeight = 0)
        val over = bars.first().measure(loose)
        val box = boxes.firstOrNull()?.measure(loose)
        val tall = box?.height ?: 0
        val slot = if (rise == 0f) tall else minOf(tall, 52.dp.roundToPx())
        layout(constraints.maxWidth, over.height + slot) {
            over.place(0, lerp(0, slot, rise))
            box?.place(0, lerp(over.height, slot - tall, rise), zIndex = 1f)
        }
    }
}

/** Tells of a swipe up or down that starts here, once a swipe. What is tapped here still gets its taps. */
@Composable
internal fun Modifier.swipesVertically(onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null): Modifier {
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    return pointerInput(Unit) {
        val far = 28.dp.toPx()
        var moved = 0f
        var told = false
        detectVerticalDragGestures(onDragStart = { moved = 0f; told = false }) { change, dy ->
            change.consume()
            moved += dy
            if (told || abs(moved) < far) return@detectVerticalDragGestures
            told = true
            if (moved < 0) up?.invoke() else down?.invoke()
        }
    }
}

/** How long the keyboard must stay hidden before the message box lets go of focus. */
private const val IME_HIDE_SETTLE_MS = 300L
