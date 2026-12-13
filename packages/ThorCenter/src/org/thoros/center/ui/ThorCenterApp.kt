/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.thoros.center.R
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.TintedIcon
import org.thoros.center.ui.components.focusRing
import org.thoros.center.ui.panes.AdvancedPane
import org.thoros.center.ui.panes.BatteryPane
import org.thoros.center.ui.panes.ControlsPane
import org.thoros.center.ui.panes.CoolingPane
import org.thoros.center.ui.panes.DisplaysPane
import org.thoros.center.ui.panes.GamesPane
import org.thoros.center.ui.panes.LightingPane
import org.thoros.center.ui.panes.OverviewPane
import org.thoros.center.ui.panes.PerformancePane

enum class Pane(
    val key: String,
    @StringRes val title: Int,
    @StringRes val railLabel: Int,
    @DrawableRes val icon: Int,
    val tint: Color,
) {
    OVERVIEW(
        "overview",
        R.string.pane_overview,
        R.string.pane_overview,
        R.drawable.ic_nav_overview,
        Color(0xFF82D3D7),
    ),
    GAMES(
        "games",
        R.string.pane_games,
        R.string.pane_games,
        R.drawable.ic_nav_games,
        Color(0xFFB6D7F4),
    ),
    PERFORMANCE(
        "performance",
        R.string.pane_performance,
        R.string.pane_performance_short,
        R.drawable.ic_nav_performance,
        Color(0xFFF6BE6B),
    ),
    COOLING(
        "cooling",
        R.string.pane_cooling,
        R.string.pane_cooling,
        R.drawable.ic_nav_cooling,
        Color(0xFF9CCBFB),
    ),
    DISPLAYS(
        "displays",
        R.string.pane_displays,
        R.string.pane_displays,
        R.drawable.ic_nav_displays,
        Color(0xFFC8B6F4),
    ),
    CONTROLS(
        "controls",
        R.string.pane_controls,
        R.string.pane_controls,
        R.drawable.ic_nav_controls,
        Color(0xFF9DD49C),
    ),
    LIGHTING(
        "lighting",
        R.string.pane_lighting,
        R.string.pane_lighting,
        R.drawable.ic_nav_lighting,
        Color(0xFFF4B3CF),
    ),
    BATTERY(
        "battery",
        R.string.pane_battery,
        R.string.pane_battery,
        R.drawable.ic_nav_battery,
        Color(0xFFB5D89A),
    ),
    ADVANCED(
        "advanced",
        R.string.pane_advanced,
        R.string.pane_advanced,
        R.drawable.ic_nav_advanced,
        Color(0xFFFFB4AB),
    );

    companion object {
        /** The pane for a Settings search key such as "cooling_fan_mode". */
        fun fromKey(key: String?): Pane? {
            if (key.isNullOrEmpty()) return null
            return entries.firstOrNull { key == it.key || key.startsWith(it.key + "_") }
        }
    }
}

/** Width from which the full navigation list replaces the rail (Material "expanded" width). */
private val WideLayoutMinWidth = 840.dp

@Composable
fun ThorCenterApp(pane: Pane, onPaneSelected: (Pane) -> Unit) {
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        UiMessages.messages.collect { snackbarHostState.showSnackbar(context.getString(it)) }
    }
    BackHandler(enabled = pane != Pane.OVERVIEW) { onPaneSelected(Pane.OVERVIEW) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val wide = maxWidth >= WideLayoutMinWidth
            Row(modifier = Modifier.fillMaxSize()) {
                if (wide) {
                    NavList(pane, onPaneSelected, Modifier.width(288.dp).fillMaxHeight())
                } else {
                    NavRail(pane, onPaneSelected, Modifier.width(96.dp).fillMaxHeight())
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (pane) {
                        Pane.OVERVIEW -> OverviewPane(compact = !wide, onNavigate = onPaneSelected)
                        Pane.GAMES -> GamesPane()
                        Pane.PERFORMANCE -> PerformancePane()
                        Pane.COOLING -> CoolingPane()
                        Pane.DISPLAYS -> DisplaysPane()
                        Pane.CONTROLS -> ControlsPane()
                        Pane.LIGHTING -> LightingPane()
                        Pane.BATTERY -> BatteryPane(compact = !wide)
                        Pane.ADVANCED -> AdvancedPane()
                    }
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
    }
}

/** The top screen's navigation: icon tiles with full labels (design "Nav"). */
@Composable
private fun NavList(selected: Pane, onSelect: (Pane) -> Unit, modifier: Modifier) {
    val sectionsLabel = stringResource(R.string.nav_sections)
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 14.dp)
                .semantics { contentDescription = sectionsLabel }
                .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_thor_center),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.nav_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Pane.entries.forEach { pane ->
            val isSelected = pane == selected
            val shape = ThorShapes.Pill
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .focusRing(shape)
                        .clip(shape)
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                Color.Transparent
                            }
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(pane) },
                        )
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TintedIcon(icon = pane.icon, tint = pane.tint, size = 34.dp)
                Text(
                    text = stringResource(pane.title),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }
}

/** The bottom screen's navigation rail (design "NavRail"). */
@Composable
private fun NavRail(selected: Pane, onSelect: (Pane) -> Unit, modifier: Modifier) {
    val sectionsLabel = stringResource(R.string.nav_sections)
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 8.dp)
                .semantics { contentDescription = sectionsLabel }
                .selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_thor_center),
            contentDescription = stringResource(R.string.app_name),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp).size(28.dp),
        )
        Pane.entries.forEach { pane ->
            val isSelected = pane == selected
            val shape = ThorShapes.Card
            val title = stringResource(pane.title)
            Column(
                modifier =
                    Modifier.width(88.dp)
                        .focusRing(shape)
                        .clip(shape)
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(pane) },
                        )
                        .semantics { contentDescription = title }
                        .heightIn(min = 60.dp)
                        .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier =
                        Modifier.size(width = 56.dp, height = 32.dp)
                            .clip(ThorShapes.Pill)
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    Color.Transparent
                                }
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(pane.icon),
                        contentDescription = null,
                        tint =
                            if (isSelected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.size(24.dp),
                    )
                }
                Text(
                    text = stringResource(pane.railLabel),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}
