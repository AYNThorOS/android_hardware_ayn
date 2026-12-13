/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.Screen
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.DpadSlider
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.MinTouch
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing
import org.thoros.center.vm.DisplaysViewModel
import org.thoros.center.vm.RefreshMode

private const val ACTION_LIVEDISPLAY = "org.lineageos.lineageparts.LIVEDISPLAY_SETTINGS"

@Composable
fun DisplaysPane() {
    val vm: DisplaysViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val screenMode by vm.screenMode.collectAsStateWithLifecycle()
    val displayGeneration by vm.displayGeneration.collectAsStateWithLifecycle()
    val keyboardOnBottom by vm.keyboardOnBottom.collectAsStateWithLifecycle()
    val forceLandscape by vm.forceLandscape.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val here = currentScreen()
    val cr = context.contentResolver
    val smartFocus by
        remember { ThorSettings.intFlow(cr, ThorSettings.SMART_FOCUS, 1) }
            .collectAsStateWithLifecycle(1)
    val appScreens by
        remember { AppScreens.flow(cr) }.collectAsStateWithLifecycle(emptyMap())
    var showAppScreens by rememberSaveable { mutableStateOf(false) }
    // Kept while the app list is shown, so Back returns to the same place.
    val scroll = rememberScrollState()

    LaunchedEffect(displayGeneration, screenMode) { vm.refresh() }

    BackHandler(enabled = showAppScreens) { showAppScreens = false }
    if (showAppScreens) {
        AppScreensList(appScreens, onBack = { showAppScreens = false })
        return
    }

    PaneScaffold(scrollState = scroll) {
        PaneHeader(title = stringResource(R.string.pane_displays))
        if (!state.loaded) return@PaneScaffold

        if (state.dual) {
            ThorCard(title = stringResource(R.string.screens_title)) {
                ScreenModeChooser(screenMode, vm::setScreenMode)
                FooterText(screenModeHint(screenMode, here))
            }
        }

        val topOn = state.topDisplayId != null && screenMode != ThorSettings.SCREEN_MODE_BOTTOM_ONLY
        val bottomOn =
            state.dual &&
                state.bottomDisplayId != null &&
                screenMode != ThorSettings.SCREEN_MODE_TOP_ONLY
        ThorCard {
            BrightnessHeader(
                linkable = state.dual,
                linked = state.linked,
                onLinkedChange = vm::setLinked,
            )
            if (topOn) {
                BrightnessSlider(
                    label = R.string.brightness_top,
                    value = state.topBrightness,
                    onValueChange = { vm.setBrightness(Screen.TOP, it) },
                )
            }
            if (bottomOn) {
                BrightnessSlider(
                    label = R.string.brightness_bottom,
                    value = state.bottomBrightness,
                    onValueChange = { vm.setBrightness(Screen.BOTTOM, it) },
                )
            }
            if (state.dual) FooterText(stringResource(R.string.brightness_footer))
        }

        val liveDisplay = remember { Intent(ACTION_LIVEDISPLAY) }
        val hasLiveDisplay = remember { isResolvable(context, liveDisplay) }
        val showRefresh = state.maxRefresh > DisplaysViewModel.STANDARD_REFRESH
        val showBottomRefresh = bottomOn && state.bottomRates.size > 1
        // Three groups instead of one long list: refresh rates, what only matters with two
        // screens, and the rest.
        val refreshCount = (if (showRefresh) 1 else 0) + (if (showBottomRefresh) 1 else 0)
        var index = 0
        if (refreshCount > 0) RowGroup {
            if (showRefresh) {
                ControlRow(
                    title = stringResource(R.string.refresh_title),
                    summary =
                        if (showBottomRefresh) {
                            stringResource(
                                R.string.refresh_summary_both_screens,
                                DisplaysViewModel.STANDARD_REFRESH,
                                state.maxRefresh,
                            )
                        } else {
                            null
                        },
                    shape = ThorShapes.vertical(index++, refreshCount),
                ) {
                    SegmentedChoice(
                        options =
                            listOf(
                                Choice(
                                    RefreshMode.STANDARD,
                                    stringResource(
                                        R.string.refresh_hz,
                                        DisplaysViewModel.STANDARD_REFRESH,
                                    ),
                                ),
                                Choice(
                                    RefreshMode.MAX,
                                    stringResource(R.string.refresh_hz, state.maxRefresh),
                                ),
                                Choice(
                                    RefreshMode.ADAPTIVE,
                                    stringResource(R.string.refresh_adaptive),
                                ),
                            ),
                        selected = state.refresh,
                        onSelect = vm::setRefreshMode,
                    )
                }
            }
            if (showBottomRefresh) {
                BottomRefreshRow(
                    rates = state.bottomRates,
                    selected = state.bottomRefresh,
                    // Standard and Max apply to the bottom screen too (see setRefreshMode).
                    setByTop = showRefresh && state.refresh != RefreshMode.ADAPTIVE,
                    topRefresh = state.refresh,
                    onSelect = vm::setBottomRefresh,
                    shape = ThorShapes.vertical(index++, refreshCount),
                )
            }
        }
        if (state.dual) {
            RowGroup {
                SectionTitle(stringResource(R.string.displays_two_screens))
                ControllerFocusRow(
                    value = state.controllerFocus,
                    onChange = vm::setControllerFocus,
                    shape = ThorShapes.vertical(0, 4),
                )
                SwitchRow(
                    title = stringResource(R.string.keyboard_bottom_title),
                    summary =
                        stringResource(
                            if (bottomOn) R.string.keyboard_bottom_summary
                            else R.string.keyboard_bottom_summary_off
                        ),
                    checked = keyboardOnBottom && bottomOn,
                    onCheckedChange = vm::setKeyboardOnBottom,
                    enabled = bottomOn,
                    shape = ThorShapes.vertical(1, 4),
                )
                SwitchRow(
                    title = stringResource(R.string.smart_focus_title),
                    summary = stringResource(R.string.smart_focus_summary),
                    checked = smartFocus != 0,
                    onCheckedChange = {
                        ThorSettings.putInt(cr, ThorSettings.SMART_FOCUS, if (it) 1 else 0)
                    },
                    shape = ThorShapes.vertical(2, 4),
                )
                LinkRow(
                    title = stringResource(R.string.app_screens_title),
                    summary =
                        if (appScreens.isEmpty()) {
                            stringResource(R.string.app_screens_summary_none)
                        } else {
                            context.resources.getQuantityString(
                                R.plurals.app_screens_summary,
                                appScreens.size,
                                appScreens.size,
                            )
                        },
                    shape = ThorShapes.vertical(3, 4),
                    onClick = { showAppScreens = true },
                )
            }
        }
        val moreCount = if (hasLiveDisplay) 2 else 1
        RowGroup {
            SwitchRow(
                title = stringResource(R.string.force_landscape_title),
                summary = stringResource(R.string.force_landscape_summary),
                checked = forceLandscape,
                onCheckedChange = vm::setForceLandscape,
                shape = ThorShapes.vertical(0, moreCount),
            )
            if (hasLiveDisplay) {
                LinkRow(
                    title = stringResource(R.string.livedisplay_title),
                    summary = stringResource(R.string.livedisplay_summary),
                    shape = ThorShapes.vertical(1, moreCount),
                    onClick = { startIfAvailable(context, liveDisplay) },
                    external = true,
                )
            }
        }
    }
}

@Composable
private fun screenModeHint(mode: Int, here: Screen): String {
    val off =
        when (mode) {
            ThorSettings.SCREEN_MODE_TOP_ONLY -> Screen.BOTTOM
            ThorSettings.SCREEN_MODE_BOTTOM_ONLY -> Screen.TOP
            else -> null
        }
    return when {
        off == null -> stringResource(R.string.screens_hint_both)
        off == here ->
            stringResource(
                if (here == Screen.TOP) {
                    R.string.screens_hint_moving_to_bottom
                } else {
                    R.string.screens_hint_moving_to_top
                }
            )
        else ->
            stringResource(
                if (off == Screen.TOP) R.string.screens_hint_top_off
                else R.string.screens_hint_bottom_off
            )
    }
}

@Composable
private fun ScreenModeChooser(selected: Int, onSelect: (Int) -> Unit) {
    val options =
        listOf(
            Triple(ThorSettings.SCREEN_MODE_BOTH, R.string.screens_both, true to true),
            Triple(ThorSettings.SCREEN_MODE_TOP_ONLY, R.string.screens_top_only, true to false),
            Triple(
                ThorSettings.SCREEN_MODE_BOTTOM_ONLY,
                R.string.screens_bottom_only,
                false to true,
            ),
        )
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (mode, label, lit) ->
            val isSelected = mode == selected
            val shape = ThorShapes.Card
            val colors = MaterialTheme.colorScheme
            Column(
                modifier =
                    Modifier.weight(1f)
                        .focusRing(shape)
                        .clip(shape)
                        .background(
                            if (isSelected) colors.secondaryContainer
                            else colors.surfaceContainerHigh
                        )
                        .border(3.dp, if (isSelected) colors.primary else Color.Transparent, shape)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(mode) },
                        )
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScreensIcon(topLit = lit.first, bottomLit = lit.second)
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) colors.onSecondaryContainer else colors.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The two screens of the device, lit or dark (decorative). */
@Composable
private fun ScreensIcon(topLit: Boolean, bottomLit: Boolean) {
    val lit = MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.surfaceContainerLowest
    val outline = MaterialTheme.colorScheme.outline
    Canvas(modifier = Modifier.size(width = 84.dp, height = 74.dp)) {
        val s = size.width / 84f
        val stroke = Stroke(width = 2f * s)
        fun screen(x: Float, y: Float, w: Float, h: Float, r: Float, on: Boolean) {
            val topLeft = Offset(x * s, y * s)
            val sz = Size(w * s, h * s)
            val radius = CornerRadius(r * s)
            drawRoundRect(if (on) lit else dark, topLeft, sz, radius)
            drawRoundRect(outline, topLeft, sz, radius, style = stroke)
        }
        screen(2f, 2f, 80f, 44f, 6f, topLit)
        screen(20f, 52f, 44f, 20f, 5f, bottomLit)
    }
}

@Composable
private fun BrightnessSlider(label: Int, value: Float, onValueChange: (Float) -> Unit) {
    val text = stringResource(label, value.roundToInt())
    Column {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        DpadSlider(
            value = value,
            onValueChange = onValueChange,
            label = text,
            valueRange = 0f..100f,
        )
    }
}

@Composable
private fun BrightnessHeader(
    linkable: Boolean,
    linked: Boolean,
    onLinkedChange: (Boolean) -> Unit,
) {
    val title = stringResource(R.string.brightness_title)
    if (!linkable) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        return
    }
    val linkLabel = stringResource(R.string.brightness_link)
    val linkDescription = stringResource(R.string.brightness_link_description)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Row(
            modifier =
                Modifier.focusRing(ThorShapes.Pill)
                    .clip(ThorShapes.Pill)
                    .toggleable(value = linked, role = Role.Switch, onValueChange = onLinkedChange)
                    .semantics { contentDescription = linkDescription }
                    .heightIn(min = MinTouch)
                    .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = linkLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Switch(checked = linked, onCheckedChange = null)
        }
    }
}

@Composable
private fun BottomRefreshRow(
    rates: List<Int>,
    selected: Int?,
    setByTop: Boolean,
    topRefresh: RefreshMode,
    onSelect: (Int) -> Unit,
    shape: Shape,
) {
    // While the top screen setting decides, show the rate it holds the bottom screen at.
    val shown =
        when {
            !setByTop -> selected
            topRefresh == RefreshMode.STANDARD -> DisplaysViewModel.STANDARD_REFRESH
            else -> rates.maxOrNull()
        }
    ControlRow(
        title = stringResource(R.string.bottom_refresh_title),
        summary =
            if (setByTop) {
                stringResource(R.string.bottom_refresh_summary_set_by_top)
            } else {
                stringResource(R.string.bottom_refresh_summary, DisplaysViewModel.STANDARD_REFRESH)
            },
        shape = shape,
        enabled = !setByTop,
    ) {
        SegmentedChoice(
            options = rates.map { Choice(it, stringResource(R.string.refresh_hz, it)) },
            selected = shown,
            onSelect = onSelect,
            enabled = !setByTop,
        )
    }
}

@Composable
private fun ControllerFocusRow(value: String, onChange: (String) -> Unit, shape: Shape) {
    ControlRow(
        title = stringResource(R.string.controller_input_title),
        summary = stringResource(R.string.controller_input_summary),
        shape = shape,
    ) {
        SegmentedChoice(
            options =
                listOf(
                    Choice(ControllerFocus.FREE, stringResource(R.string.controller_follows_focus)),
                    Choice(ControllerFocus.TOP, stringResource(R.string.controller_top)),
                    Choice(ControllerFocus.BOTTOM, stringResource(R.string.controller_bottom)),
                ),
            selected = value,
            onSelect = onChange,
        )
    }
}
