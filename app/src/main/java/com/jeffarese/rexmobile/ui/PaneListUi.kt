package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PaneSearch(
    query: String,
    hint: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    onFocused: () -> Unit = {},
    surface: Color = Rex.bg,
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focus.requestFocus()
            onFocused()
        }
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(surface)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = Rex.textDim, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            query, onChange, singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Rex.text),
            cursorBrush = SolidColor(Rex.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); manager.clearFocus() }),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, color = Rex.textDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Close, "Clear", tint = Rex.textDim, modifier = Modifier.size(19.dp))
            }
        } else Spacer(Modifier.width(12.dp))
    }
}

@Composable
internal fun HostCount(online: Int, total: Int, onHosts: () -> Unit) {
    if (total == 0) return
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = "Manage hosts", onClick = onHosts),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.clip(CircleShape).background(Rex.surface).padding(start = 11.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).background(if (online == total) Rex.online else Rex.blocked, CircleShape))
            Text("$online/$total hosts", color = Rex.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun BoardFilters(board: List<BoardEntry>, active: BoardGroup?, select: (BoardGroup?) -> Unit) {
    val counts = board.groupingBy { it.group }.eachCount()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        (listOf(null) + BoardGroup.entries).forEach { group ->
            val count = counts[group] ?: 0
            if (group != null && count == 0 && group != active) return@forEach
            val chosen = active == group
            val label = group?.label ?: "All"
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape)
                    .testTag("filter:$label").semantics { selected = chosen }
                    .clickable(role = Role.Button) { select(if (chosen) null else group) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.clip(CircleShape).background(if (chosen) Rex.accentSoft else Rex.surfaceHigh)
                        .border(if (chosen) 1.dp else 0.5.dp, if (chosen) Rex.accent else Rex.divider, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (group != null) Box(Modifier.size(7.dp).background(group.color(), CircleShape))
                    Text(label, color = if (chosen) Rex.accent else Rex.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    if (group != null) Text(count.toString(), color = Rex.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun PaneResult(
    pane: PaneRow,
    draft: Boolean,
    onOpen: (Target) -> Unit,
    modifier: Modifier = Modifier,
    showSpace: Boolean = true,
    showPath: Boolean = true,
    surface: Color = Rex.surface,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(surface)
            .clickable(role = Role.Button, enabled = pane.online) { onOpen(pane.target) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ProgramIcon(pane.program, 29.dp)
            if (pane.online && pane.group != null) {
                Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(pane.group.color(), CircleShape)
                    .border(1.dp, Rex.surface, CircleShape))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pane.title, color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!pane.online) Text("Offline", fontSize = 13.sp, color = Rex.textDim)
            else if (pane.group != null) Text(pane.group.label, color = pane.group.color(), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(pane.source(showSpace, showPath), color = Rex.textDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        if (draft) {
            Icon(Icons.Outlined.Edit, null, tint = Rex.accent, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Draft", color = Rex.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        } else if (pane.online) {
            Icon(Icons.Outlined.ChevronRight, null, tint = Rex.textDim, modifier = Modifier.size(19.dp))
        }
    }
}
