package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.AgentPicker
import com.jeffarese.rexmobile.terminal.AgentPicker.Page
import com.jeffarese.rexmobile.terminal.ScreenInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun AgentButtons(
    agent: Agent, model: String?, effort: String?, access: AgentAccess,
    onStep: ((Boolean) -> Unit)? = null, onOpen: (Boolean) -> Unit,
) {
    val tint = Rex.palette.readable(Rex.accent)
    val level = effort?.replaceFirstChar(Char::uppercase)
    val stepper = agent == Agent.CODEX && onStep != null
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun RowScope.action(label: String, value: String?, isEffort: Boolean) {
            val cycle = agent == Agent.AMP || isEffort && agent in listOf(Agent.OPENCODE, Agent.PI, Agent.OMP)
            Row(
                Modifier.weight(if (isEffort || stepper) 1f else 1.35f).height(50.dp).padding(vertical = 2.dp)
                    .clip(shape).background(Rex.keyBg).border(0.5.dp, Rex.divider, shape)
                    .clickable(access.canSelect, role = Role.Button) { onOpen(isEffort) }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    !access.canSelect -> Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp), tint = Rex.textDim)
                    isEffort && value != null -> EffortMeter(value, Modifier.size(20.dp, 15.dp))
                    isEffort -> Icon(Icons.Outlined.SignalCellularAlt, null, Modifier.size(19.dp), tint = tint)
                    !stepper -> ProgramIcon(agent.name.lowercase(), size = 20.dp)
                }
                Column(Modifier.weight(1f)) {
                    if (value != null || !access.canSelect) Text(label, color = Rex.textDim, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                    Text(access.reason ?: value ?: label, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (access.canSelect) Rex.text else Rex.textDim)
                }
                if (access.canSelect) Icon(if (cycle) Icons.Outlined.Refresh else Icons.Outlined.ExpandMore,
                    null, Modifier.size(17.dp), tint = Rex.textDim)
            }
        }
        action(agent.modelLabel, model, false)
        if (stepper) {
            val haptics = rememberViewHaptics()
            Row(
                Modifier.weight(1.48f).height(50.dp).padding(vertical = 2.dp)
                    .clip(shape).background(Rex.keyBg).border(0.5.dp, Rex.divider, shape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                @Composable fun step(higher: Boolean) {
                    IconButton(
                        onClick = { haptics.keyTap(); onStep(higher) }, enabled = access.canStep,
                        modifier = Modifier.width(48.dp).fillMaxHeight(),
                    ) {
                        Icon(if (higher) Icons.Outlined.Add else Icons.Outlined.Remove,
                            if (higher) "Increase effort" else "Decrease effort",
                            Modifier.size(21.dp), tint = if (access.canStep) tint else Rex.textFaint)
                    }
                }
                step(false)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(access.canSelect, role = Role.Button) { onOpen(true) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (level != null) Text("Effort", color = Rex.textDim, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                    Text(level ?: "Effort", color = if (access.canSelect || access.canStep) Rex.text else Rex.textDim,
                        fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                step(true)
            }
        } else agent.effort?.let { action(it, level, true) }
    }
}

/** A cancelled Material transition can leave a visible sheet in Hidden indefinitely. */
internal suspend fun awaitPickerEntrance(expanded: () -> Boolean): Boolean =
    withTimeoutOrNull(900L) { snapshotFlow(expanded).first { it } } ?: false

/** Only drive a menu we opened. Each transition waits for a new frame from the same pane. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentSelector(
    agent: Agent, effortFirst: Boolean, info: State<ScreenInfo>, controls: TerminalControls,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Keep the loading layout stable while Material computes its expanded anchor.
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(sheet) {
        val settled = awaitPickerEntrance { sheet.currentValue == SheetValue.Expanded }
        entered = true
        if (!settled) {
            // Re-anchor after the rows have been measured. Never re-send the CLI shortcut.
            withFrameNanos { }
            if (!sheet.isVisible) sheet.expand()
        }
    }
    val menu = if (entered) info.value.picker?.takeIf(agent::accepts) else null
    var busy by remember { mutableStateOf(true) }
    var warning by remember { mutableStateOf<String?>(null) }
    var effortOnly by remember { mutableStateOf(effortFirst) }
    val tint = Rex.palette.readable(Rex.accent)

    fun live() = info.value.takeUnless { it.interruptible }?.picker?.takeIf(agent::accepts)
    suspend fun changed(old: AgentPicker?): AgentPicker? =
        withTimeoutOrNull(4500) { snapshotFlow { live() }.first { it != old } }

    fun act(block: suspend (AgentPicker) -> Unit) {
        if (busy || menu == null || menu != live()) return
        busy = true
        warning = null
        scope.launch {
            try {
                if (menu == live()) block(menu)
            } finally { busy = false }
        }
    }

    suspend fun applyChoice(from: AgentPicker) {
        if (live() != from) return
        if (from.sessionOnly && (agent == Agent.CLAUDE || agent == Agent.CODEX)) controls.type("s")
        else controls.key(KeyEvent.KEYCODE_ENTER)
        // Keep the terminal menu covered until the remote CLI actually leaves it.
        changed(from)
        if (live() == null) onClose() else warning = "The menu is still open. Check the selection."
    }

    suspend fun advance(from: AgentPicker) {
        if (live() != from) return
        controls.key(KeyEvent.KEYCODE_ENTER)
        changed(from)
        when (live()) {
            null -> onClose()
            from -> warning = "No response. Check the terminal."
            else -> Unit
        }
    }

    LaunchedEffect(Unit) {
        val first = changed(null)
        if (first == null) {
            warning = "No matching menu yet. You can continue in the terminal."
        } else if (effortFirst && first.page == Page.CODEX && first.selected.current) {
            advance(first)
        }
        busy = false
    }

    fun cancel() {
        if (menu == null) return onClose()
        act { initial ->
            var current = initial
            // Codex backs out one page at a time. Never send Esc to the composer.
            repeat(3) {
                if (live() != current) return@act
                controls.interrupt()
                if (current.page != Page.REASONING && current.page != Page.ADVANCED) return@act onClose()
                val next = changed(current) ?: return@act onClose()
                if (next.page != Page.CODEX && !(current.page == Page.ADVANCED && next.page == Page.REASONING)) return@act
                current = next
            }
        }
    }

    fun move(delta: Int, horizontal: Boolean = false) = act { from ->
        controls.movePicker(delta, horizontal)
        if (changed(from) == null && live() == from) warning = "No change. Check the terminal."
    }

    fun choose(index: Int) = act { from ->
        val target = from.rows[index]
        if (from.focus != index) {
            controls.movePicker(index - from.focus)
            val reached = withTimeoutOrNull(3500) {
                snapshotFlow { live() }.first { it == null || it.page != from.page || it.selected == target }
            }
            if (reached == null || reached.page != from.page || reached.selected != target) {
                warning = "Selection changed. Check the highlighted row."
                return@act
            }
        }
        val focused = live() ?: return@act
        if (focused.page != from.page || focused.model != from.model || focused.selected != target) return@act
        when {
            focused.page == Page.CODEX || target.more -> advance(focused)
            agent == Agent.CODEX && focused.sessionOnly -> applyChoice(focused)
        }
    }

    val claude = menu?.page == Page.CLAUDE
    val isEffort = menu?.page == Page.REASONING || menu?.page == Page.ADVANCED
    val compact = claude && effortOnly && menu?.effort != null
    ModalBottomSheet(
        onDismissRequest = { if (busy) onClose() else cancel() }, containerColor = Rex.surface,
        scrimColor = Rex.bg.copy(alpha = 0.82f),
        sheetState = sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Rex.divider) },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgramIcon(agent.name.lowercase(), size = 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(menu?.model ?: if (compact) menu!!.selected.label else agent.title,
                        color = Rex.textDim, fontSize = 13.sp)
                    Text(when {
                        menu?.page == Page.ADVANCED -> "Advanced reasoning"
                        isEffort || compact -> "Reasoning effort"
                        claude -> "Model & effort"
                        else -> "Choose model"
                    }, color = Rex.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = ::cancel, enabled = !busy || menu == null) {
                    Icon(Icons.Outlined.Close, "Cancel", tint = Rex.textDim)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (busy || !entered) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Rex.accent)
            else HorizontalDivider(thickness = 2.dp, color = Rex.divider)
            Spacer(Modifier.height(8.dp))
            if (menu != null) {
                if (menu.page == Page.ADVANCED) Text("Uses your limits faster", color = Rex.error, fontSize = 14.sp)
                if (!compact) {
                    if (menu.above) TextButton(onClick = { move(-menu.focus - 1) }, enabled = !busy) { Text("Previous models") }
                    menu.rows.forEachIndexed { index, row ->
                        val focused = index == menu.focus
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
                                .background(if (focused) Rex.accentSoft else Rex.surface)
                                .clickable(!busy, role = Role.Button) { choose(index) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isEffort && !row.more) EffortMeter(row.label, Modifier.size(22.dp, 16.dp))
                            Text(row.label, Modifier.weight(1f), color = if (focused) tint else Rex.text,
                                fontSize = 16.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal)
                            if (row.current) Text("Current", color = Rex.textDim, fontSize = 12.sp)
                            if (row.more || menu.page == Page.CODEX) Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textDim)
                            else if (focused) Icon(Icons.Outlined.Check, "Selected", tint = tint)
                        }
                    }
                    if (menu.below) TextButton(onClick = { move(menu.rows.size - menu.focus) }, enabled = !busy) { Text("Next models") }
                } else TextButton(onClick = { effortOnly = false }) { Text("Change model") }
                if (claude && menu.effort != null) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Rex.keyBg, RoundedCornerShape(16.dp))
                        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ move(-1, true) }, enabled = !busy) { Icon(Icons.Outlined.Remove, "Lower effort", tint = tint) }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(menu.effort, color = Rex.text, fontWeight = FontWeight.Bold)
                            Text("Effort", color = Rex.textDim, fontSize = 12.sp)
                        }
                        IconButton({ move(1, true) }, enabled = !busy) { Icon(Icons.Outlined.Add, "Raise effort", tint = tint) }
                    }
                }
                if (menu.page == Page.GEMINI) {
                    TextButton(onClick = { act { controls.key(KeyEvent.KEYCODE_TAB); changed(it) } }, enabled = !busy) {
                        Text(if (menu.sessionOnly) "Use as default instead" else "Use for this session instead")
                    }
                }
                if (menu.page != Page.CODEX && !menu.selected.more && (!isEffort || !menu.sessionOnly)) {
                    Button(
                        onClick = { act { applyChoice(it) } },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(when {
                        menu.sessionOnly -> "Apply to this session"
                        menu.page == Page.OPENCODE -> "Use model"
                        else -> "Save as default"
                    }) }
                } else if (isEffort && menu.sessionOnly) {
                    Text("Tap a level to apply it to this session.", color = Rex.textDim, fontSize = 13.sp)
                }
                if (isEffort) TextButton(onClick = { act { controls.interrupt(); changed(it) } }, enabled = !busy) {
                    Text(if (menu.page == Page.ADVANCED) "Back to effort" else "Change model")
                }
            } else if (busy || !entered) Text("Reading available choices…", Modifier.padding(vertical = 16.dp), color = Rex.textDim)
            else if (warning == null) Text("The menu changed. Continue in the terminal.", color = Rex.textDim)
            warning?.let { Text(it, color = Rex.textDim, fontSize = 14.sp) }
            TextButton(onClick = onClose, enabled = !busy) { Text("Use terminal", color = Rex.textDim) }
        }
    }
}

/** These CLIs expect a provider model ID. Never send editable text as an unbounded command. */
@Composable
internal fun ModelNameDialog(agent: Agent, onApply: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val command = modelCommand(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { ProgramIcon(agent.name.lowercase()) },
        title = { Text("Change ${agent.title} model") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text("Model ID") }, isError = name.isNotEmpty() && command == null,
                supportingText = { Text(if (command != null) command else "Enter a model ID from your provider.") },
            )
        },
        confirmButton = {
            TextButton(onClick = { command?.let(onApply) }, enabled = command != null) { Text("Use model") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
