package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.DetectedCommand

/**
 * Floating one-tap pill shown over the bottom of the terminal whenever a terminal command is
 * detected on screen. Tapping copies the newest command immediately; tapping the count badge
 * opens all detected commands.
 */
@Composable
fun CommandCopyPill(
    commands: List<DetectedCommand>,
    recentlyCopied: String?,
    onCopy: (String) -> Unit,
    onShowAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = commands.firstOrNull()
    AnimatedVisibility(
        visible = primary != null,
        enter = slideInVertically { it / 2 } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
        modifier = modifier,
    ) {
        val cmd = primary ?: return@AnimatedVisibility
        val isCopied = recentlyCopied == cmd.command
        val shape = RoundedCornerShape(50)
        Row(
            Modifier
                .keepTapsOffTerminal()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .widthIn(max = 360.dp)
                .shadow(10.dp, shape)
                .clip(shape)
                .background(Rex.surfaceHigh.copy(alpha = 0.96f))
                .border(0.75.dp, if (isCopied) Rex.done else Rex.divider, shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .clickable(role = Role.Button) { onCopy(cmd.command) }
                    .semantics { contentDescription = "Copy command: ${cmd.command}" }
                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    null,
                    tint = if (isCopied) Rex.done else Rex.accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    if (isCopied) "Copied command" else cmd.command,
                    color = if (isCopied) Rex.done else Rex.text,
                    fontFamily = if (isCopied) null else Rex.mono,
                    fontWeight = if (isCopied) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (commands.size > 1) {
                Text(
                    "+${commands.size - 1}",
                    color = Rex.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Rex.accentSoft)
                        .clickable(role = Role.Button, onClick = onShowAll)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Close, "Dismiss command copy", tint = Rex.textFaint, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/**
 * Bottom sheet showing every terminal command detected on screen, with one-tap Copy and Paste buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedCommandsSheet(
    commands: List<DetectedCommand>,
    onCopy: (String) -> Unit,
    onPaste: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Rex.surface,
        contentColor = Rex.text,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Terminal, null, tint = Rex.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Commands on screen", color = Rex.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close", tint = Rex.textDim) }
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                commands.forEach { detected ->
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Rex.bg)
                            .border(0.5.dp, Rex.divider, shape)
                            .clickable {
                                onCopy(detected.command)
                                onDismiss()
                            }
                            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            detected.command,
                            color = Rex.text,
                            fontFamily = Rex.mono,
                            fontSize = 13.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                onCopy(detected.command)
                                onDismiss()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "Copy command", tint = Rex.accent, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                onPaste(detected.command)
                                onDismiss()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Outlined.ContentPaste, "Paste into terminal", tint = Rex.textDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
