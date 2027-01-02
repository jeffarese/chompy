package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.PaneId
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalSheet(
    title: String,
    source: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Fill the space below the status bar. A fraction of the space inside the sheet varies
        // with its offset, moving the expanded anchor and restarting the spring during a fling.
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        containerColor = Rex.surface, contentColor = Rex.text, shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            val compact = maxHeight < 340.dp
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title, color = Rex.text, fontSize = if (compact) 18.sp else 21.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (!compact) Text(source, color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close", tint = Rex.textDim) }
                }
                if (!compact) Spacer(Modifier.height(14.dp))
                content()
            }
        }
    }
}

@Composable
internal fun TerminalSwitcher(
    model: AppModel,
    current: PaneId?,
    source: String,
    onOpen: (Target) -> Unit,
    onDismiss: () -> Unit,
) {
    val hosts by model.hostStates.collectAsState()
    val directory = remember(hosts, current) {
        hosts
            .flatMap { (host, state) -> paneRows(host, state) }
            .filter { it.id != current }
    }
    val showSpaces by model.settings.homeShowSpaces.flow.collectAsState()
    val showPaths by model.settings.homeShowPaths.flow.collectAsState()
    var query by remember { mutableStateOf("") }
    val rows = remember(directory, query) {
        val words = searchWords(query)
        directory.filter { it.matches(words) }
    }
    val recent = remember(rows) { recentRows(rows, model.recentPanes) }
    val other = remember(rows, recent) { rows - recent.toSet() }
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    TerminalSheet("Switch terminal", source, onDismiss) {
        PaneSearch(query, "Search hosts, tasks or folders", onChange = { query = it })
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (rows.isEmpty()) item {
                Text(
                    if (directory.isEmpty()) "No other terminals are open." else "No matching terminals.",
                    color = Rex.textDim, modifier = Modifier.padding(vertical = 22.dp),
                )
            }
            listOf("Recent" to recent, "Other terminals" to other).forEach { (label, panes) ->
                if (panes.isNotEmpty()) {
                    item(label) {
                        Text(
                            label.uppercase(), fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold,
                            color = Rex.textDim, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                        )
                    }
                    items(panes, key = { it.id.tag }) { pane ->
                        PaneResult(
                            pane, draft = !model.drafts[pane.id].isNullOrEmpty(), onOpen = onOpen,
                            showSpace = showSpaces, showPath = showPaths, surface = Rex.bg,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
internal fun FindOutputSheet(
    source: String,
    snapshot: OutputSnapshot,
    onRefresh: () -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val needle = query.trim()
    val results = remember(needle, snapshot) { snapshot.find(needle) }
    val list = rememberLazyListState()
    var copied by remember(snapshot) { mutableStateOf<Int?>(null) }
    LaunchedEffect(copied) {
        if (copied != null) {
            delay(1_500)
            copied = null
        }
    }
    LaunchedEffect(needle, snapshot) { list.scrollToItem(0) }
    TerminalSheet("Find in output", source, onDismiss) {
        PaneSearch(query, "Find text in recent output", onChange = { query = it }, autoFocus = true)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val summary = when {
                needle.isEmpty() -> "Recent lines"
                results.size == 1 -> "1 matching line"
                else -> "${results.size} matching lines"
            }
            Text("$summary · Newest first", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, null, tint = Rex.accent, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Refresh", color = Rex.accent)
            }
        }
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (results.isEmpty()) item {
                Text(
                    if (snapshot.lines.isEmpty()) "No output yet. Refresh once the terminal has connected."
                    else "No matches in this snapshot. Try different text or refresh for newer output.",
                    color = Rex.textDim, modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            items(results, key = { it }) { index ->
                val shape = RoundedCornerShape(15.dp)
                Column(
                    Modifier.fillMaxWidth().clip(shape).background(Rex.bg).border(.5.dp, Rex.divider, shape)
                        .padding(start = 14.dp, end = 12.dp, bottom = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Line ${index + 1}", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onCopy(snapshot.lines[index]); copied = index }) {
                            Icon(Icons.Outlined.ContentCopy, null, tint = Rex.accent, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (copied == index) "Copied" else "Copy line", color = Rex.accent, fontSize = 13.sp)
                        }
                    }
                    val preview = snapshot.preview(index, needle)
                    val mark = SpanStyle(color = Rex.accent, background = Rex.accentSoft, fontWeight = FontWeight.Bold)
                    Text(
                        buildAnnotatedString {
                            append(preview)
                            if (needle.isNotEmpty()) {
                                var at = preview.indexOf(needle, ignoreCase = true)
                                while (at >= 0) {
                                    addStyle(mark, at, at + needle.length)
                                    at = preview.indexOf(needle, at + needle.length, ignoreCase = true)
                                }
                            }
                        },
                        color = Rex.text, fontFamily = Rex.mono, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                    val next = snapshot.lines.getOrNull(index + 1)
                    if (needle.isNotEmpty() && !next.isNullOrBlank() && !next.contains(needle, ignoreCase = true)) {
                        Text(
                            snapshot.preview(index + 1, ""), color = Rex.textDim, fontFamily = Rex.mono, fontSize = 12.sp,
                            lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            item {
                Text(
                    "Snapshot of recent output on this phone", fontSize = 12.sp, color = Rex.textDim,
                    modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
                )
            }
        }
    }
}
