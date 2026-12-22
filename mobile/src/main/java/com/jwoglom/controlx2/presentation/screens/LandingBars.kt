package com.jwoglom.controlx2.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.screens.sections.components.home.linkWords
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.prettyPumpName
import com.jwoglom.controlx2.shared.util.shortTimeAgo

/** The link to the pump, in the words and the colour the app uses for it everywhere. */
internal enum class PumpLink { CONNECTED, RECONNECTING, OFF }

@Composable
internal fun rememberPumpLink(): PumpLink {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected by ds.pumpConnected.observeAsState()
    return when {
        connected == true -> PumpLink.CONNECTED
        LocalInspectionMode.current || Prefs(context).serviceEnabled() -> PumpLink.RECONNECTING
        else -> PumpLink.OFF
    }
}

@Composable
private fun PumpLink.color(): Color = when (this) {
    PumpLink.CONNECTED -> Cx.colors.glucoseInRange
    PumpLink.RECONNECTING -> Cx.colors.glucoseHigh
    PumpLink.OFF -> Cx.colors.textMuted
}

/** "Updated 12s ago" while connected, "Last heard 4m ago" when not. */
@Composable
private fun lastHeard(link: PumpLink): String? {
    val ds = LocalDataStore.current
    val lastMessage by ds.pumpLastMessageTimestamp.observeAsState()
    val lastConnection by ds.pumpLastConnectionTimestamp.observeAsState()
    intervalOf(10)
    val at = lastMessage ?: lastConnection.takeIf { link != PumpLink.CONNECTED } ?: return null
    val ago = shortTimeAgo(at, nowThresholdSeconds = 5)
    return if (link == PumpLink.CONNECTED) "Updated ${if (ago == "now") "just now" else ago}" else "Last heard $ago"
}

/** Top of the home page: which pump, whether the app hears it, and how fresh the figures are. */
@Composable
internal fun PumpHeader(onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val ds = LocalDataStore.current
    val link = rememberPumpLink()
    val name by ds.setupDeviceName.observeAsState()
    val stage by ds.pumpSetupStage.observeAsState()
    val heard = lastHeard(link)

    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 62.dp)
            .padding(start = CxSpace.Screen + 4.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(link.color().copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(link.color()))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when (link) {
                    PumpLink.CONNECTED -> name?.let { prettyPumpName(it) } ?: "Connected"
                    PumpLink.RECONNECTING -> linkWords(stage)
                    PumpLink.OFF -> "Pump link is off"
                },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                when (link) {
                    PumpLink.CONNECTED -> heard ?: "Connected"
                    else -> listOfNotNull(name?.let { prettyPumpName(it) }, heard).joinToString("  ·  ").ifEmpty { "Not connected" }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (link == PumpLink.CONNECTED) Cx.colors.textMuted else link.color(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CxIconButton(Icons.Rounded.Refresh, "Refresh", onRefresh, enabled = link == PumpLink.CONNECTED)
    }
}

/** Top of the other tabs: a large title, and the link when something is wrong with it. */
@Composable
internal fun TabHeader(title: String, modifier: Modifier = Modifier) {
    val link = rememberPumpLink()
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 62.dp)
            .padding(start = CxSpace.Screen + 4.dp, end = CxSpace.Screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
        if (link != PumpLink.CONNECTED) {
            Row(
                Modifier.clip(CircleShape).background(link.color().copy(alpha = 0.14f)).padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(link.color()))
                Text(
                    if (link == PumpLink.RECONNECTING) "Reconnecting" else "Link off",
                    style = MaterialTheme.typography.labelMedium,
                    color = link.color(),
                )
            }
        }
    }
}

/** The tabs, with the bolus button in the middle, one tap away from every one of them. */
@Composable
internal fun LandingBottomBar(
    selected: LandingSection,
    alertCount: Int,
    onSelect: (LandingSection) -> Unit,
    onBolus: () -> Unit,
) {
    val c = Cx.colors
    val tabs = LandingSection.values().filter { it.showInNav }
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .height(66.dp)
                .padding(horizontal = 6.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.take(2).forEach { BarTab(it, it == selected.tab, if (it == LandingSection.NOTIFICATIONS) alertCount else 0) { onSelect(it) } }
            Box(Modifier.weight(1.15f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                BolusButton(onBolus, Modifier.offset(y = (-9).dp))
            }
            tabs.drop(2).forEach { BarTab(it, it == selected.tab, 0) { onSelect(it) } }
        }
    }
}

@Composable
private fun BolusButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Cx.colors
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .shadow(if (c.isDark) 0.dp else 8.dp, shape, ambientColor = c.accent, spotColor = c.accent)
            .clip(shape)
            .background(c.accent)
            .clickable(role = Role.Button, onClick = onClick)
            .size(width = 72.dp, height = 62.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(CxIcons.Drop, null, tint = c.onAccent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text("Bolus", style = MaterialTheme.typography.labelMedium, color = c.onAccent)
    }
}

@Composable
private fun RowScope.BarTab(section: LandingSection, on: Boolean, badge: Int, onClick: () -> Unit) {
    val c = Cx.colors
    val color = if (on) c.text else c.textMuted
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = on, role = Role.Tab, onClick = onClick,
                interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = 36.dp),
            )
            .semantics { if (badge > 0) contentDescription = "${section.label}, $badge active" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(section.icon, null, tint = color, modifier = Modifier.size(25.dp))
            if (badge > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 10.dp, y = (-6).dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(c.danger)
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("$badge", style = MaterialTheme.typography.labelSmall, color = c.onDanger) }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(section.label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}
