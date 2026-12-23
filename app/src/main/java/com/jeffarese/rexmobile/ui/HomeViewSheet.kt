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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.HomeGrouping

/**
 * Bottom sheet for configuring how Home groups and displays agents, spaces, and terminals.
 * Changes apply immediately so the user can see Home update live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeViewSheet(
    grouping: HomeGrouping,
    showSpaces: Boolean,
    showPaths: Boolean,
    watchOnly: Boolean,
    onGrouping: (HomeGrouping) -> Unit,
    onShowSpaces: (Boolean) -> Unit,
    onShowPaths: (Boolean) -> Unit,
    onWatchOnly: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptics = rememberViewHaptics()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Rex.surface,
        contentColor = Rex.text,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Home view", color = Rex.text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Choose how agents and sessions are grouped", color = Rex.textDim, fontSize = 13.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "Close", tint = Rex.textDim)
                }
            }

            // One-tap presets
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetChip(
                    label = "Agents status only",
                    active = grouping == HomeGrouping.STATUS && !showSpaces && watchOnly,
                ) {
                    haptics.confirm()
                    onGrouping(HomeGrouping.STATUS)
                    onShowSpaces(false)
                    onWatchOnly(true)
                }
                PresetChip(
                    label = "By machine",
                    active = grouping == HomeGrouping.MACHINE && !showSpaces,
                ) {
                    haptics.confirm()
                    onGrouping(HomeGrouping.MACHINE)
                    onShowSpaces(false)
                    onWatchOnly(false)
                }
                PresetChip(
                    label = "Default",
                    active = grouping == HomeGrouping.SPACES && showSpaces && showPaths && !watchOnly,
                ) {
                    haptics.confirm()
                    onGrouping(HomeGrouping.SPACES)
                    onShowSpaces(true)
                    onShowPaths(true)
                    onWatchOnly(false)
                }
            }

            // Grouping selector
            Spacer(Modifier.height(18.dp))
            Text(
                "GROUP BY",
                color = Rex.textFaint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Rex.bg)
                    .border(0.5.dp, Rex.divider, RoundedCornerShape(16.dp)),
            ) {
                HomeGrouping.entries.forEachIndexed { idx, mode ->
                    val selected = grouping == mode
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected, role = Role.RadioButton) {
                                haptics.keyTap()
                                onGrouping(mode)
                            }
                            .background(if (selected) Rex.accentSoft.copy(alpha = 0.55f) else Rex.bg)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            mode.icon(),
                            null,
                            tint = if (selected) Rex.accent else Rex.textDim,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                mode.label,
                                color = Rex.text,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                            Text(mode.subtitle, color = Rex.textFaint, fontSize = 12.sp)
                        }
                        if (selected) {
                            Box(
                                Modifier.size(22.dp).clip(CircleShape).background(Rex.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Check, null, tint = Rex.onAccent, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    if (idx < HomeGrouping.entries.lastIndex) {
                        HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 46.dp))
                    }
                }
            }

            // Display switches
            Spacer(Modifier.height(18.dp))
            Text(
                "SHOW ON HOME",
                color = Rex.textFaint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Rex.bg)
                    .border(0.5.dp, Rex.divider, RoundedCornerShape(16.dp)),
            ) {
                ViewToggleRow(
                    title = "Space indicators",
                    subtitle = "Show space headers and space names on cards",
                    checked = showSpaces,
                    onCheckedChange = { haptics.keyTap(); onShowSpaces(it) },
                )
                HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 14.dp))
                ViewToggleRow(
                    title = "Agents only",
                    subtitle = "Every agent, newest first, and no plain shells",
                    checked = watchOnly,
                    onCheckedChange = { haptics.keyTap(); onWatchOnly(it) },
                )
                HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 14.dp))
                ViewToggleRow(
                    title = "Folder paths",
                    subtitle = "Show working directory under each item",
                    checked = showPaths,
                    onCheckedChange = { haptics.keyTap(); onShowPaths(it) },
                )
            }
        }
    }
}

private fun HomeGrouping.icon(): ImageVector = when (this) {
    HomeGrouping.SPACES -> Icons.Outlined.ViewAgenda
    HomeGrouping.STATUS -> Icons.Outlined.NotificationsActive
    HomeGrouping.MACHINE -> Icons.Outlined.Computer
    HomeGrouping.FLAT -> Icons.AutoMirrored.Outlined.FormatListBulleted
}

@Composable
private fun PresetChip(label: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        color = if (active) Rex.onAccent else Rex.text,
        fontSize = 13.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        modifier = Modifier
            .clip(shape)
            .background(if (active) Rex.accent else Rex.surfaceHigh)
            .border(0.5.dp, if (active) Rex.accent else Rex.divider, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}

@Composable
private fun ViewToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Rex.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Rex.textFaint, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Rex.onAccent,
                checkedTrackColor = Rex.accent,
                uncheckedThumbColor = Rex.textDim,
                uncheckedTrackColor = Rex.surfaceHigh,
            ),
        )
    }
}
