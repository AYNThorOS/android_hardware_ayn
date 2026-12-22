/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.AppScreens
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.displays.PixelRefreshActivity
import org.thoros.center.displays.Screen
import org.thoros.center.ui.Section
import org.thoros.center.ui.TabHints
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneScaffold
import org.thoros.center.ui.components.RestoreFocus
import org.thoros.center.ui.components.SectionLabel
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SwitchRow
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.ThorSlider
import org.thoros.center.ui.components.opener
import org.thoros.center.ui.components.paneSection
import org.thoros.center.ui.components.rememberOpener
import org.thoros.center.vm.DisplaysViewModel
import org.thoros.center.vm.RefreshMode

private const val ACTION_LIVEDISPLAY = "org.lineageos.lineageparts.LIVEDISPLAY_SETTINGS"
private const val OPENER_APP_SCREENS = "app_screens"

/**
 * Screens: which screens are on, brightness, refresh rates, how the two screens work together,
 * and the rest of the display settings, as sections.
 */
@Composable
fun ScreensTab(sections: SectionState) {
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
    val keyboardWakes by
        remember { ThorSettings.intFlow(cr, ThorSettings.KEYBOARD_WAKES_BOTTOM, 1) }
            .collectAsStateWithLifecycle(1)
    val bottomNav by
        remember { ThorSettings.intFlow(cr, ThorSettings.BOTTOM_NAV, 0) }
            .collectAsStateWithLifecycle(0)
    val lidIgnoreKeys by
        remember { ThorSettings.intFlow(cr, ThorSettings.LID_IGNORE_KEYS, 1) }
            .collectAsStateWithLifecycle(1)
    val pixelShift by
        remember { ThorSettings.intFlow(cr, ThorSettings.PIXEL_SHIFT, 0) }
            .collectAsStateWithLifecycle(0)
    val appScreens by remember { AppScreens.flow(cr) }.collectAsStateWithLifecycle(emptyMap())
    var showAppScreens by rememberSaveable { mutableStateOf(false) }
    val opener = rememberOpener()

    LaunchedEffect(displayGeneration, screenMode) { vm.refresh() }

    if (showAppScreens) {
        AppScreensList(appScreens, onBack = { showAppScreens = false })
        return
    }

    TabHints(sections)
    RestoreFocus(opener)
    PaneScaffold(sections.scroll) {
        if (!state.loaded) return@PaneScaffold

        if (state.dual) {
            Column(modifier = Modifier.fillMaxWidth().paneSection(sections, Section.SCREENS)) {
                SectionLabel(stringResource(R.string.screens_title))
                SegmentedChoice(
                    options =
                        listOf(
                            Choice(
                                ThorSettings.SCREEN_MODE_BOTH,
                                stringResource(R.string.screens_both),
                            ),
                            Choice(
                                ThorSettings.SCREEN_MODE_TOP_ONLY,
                                stringResource(R.string.screens_top_only),
                            ),
                            Choice(
                                ThorSettings.SCREEN_MODE_BOTTOM_ONLY,
                                stringResource(R.string.screens_bottom_only),
                            ),
                        ),
                    selected = screenMode,
                    onSelect = vm::setScreenMode,
                    fill = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FooterText(screenModeHint(screenMode, here), Modifier.padding(top = 10.dp))
            }
        }

        val topOn = state.topDisplayId != null && screenMode != ThorSettings.SCREEN_MODE_BOTTOM_ONLY
        val bottomOn =
            state.dual &&
                state.bottomDisplayId != null &&
                screenMode != ThorSettings.SCREEN_MODE_TOP_ONLY
        Column(modifier = Modifier.fillMaxWidth().paneSection(sections, Section.BRIGHTNESS)) {
            LabeledGroup(label = stringResource(R.string.brightness_title)) {
                val count =
                    (if (state.dual) 1 else 0) + (if (topOn) 1 else 0) + (if (bottomOn) 1 else 0)
                var index = 0
                if (state.dual) {
                    SwitchRow(
                        title = stringResource(R.string.brightness_link),
                        summary = null,
                        checked = state.linked,
                        onCheckedChange = vm::setLinked,
                        shape = ThorShapes.vertical(index++, count),
                    )
                }
                if (topOn) {
                    BrightnessSlider(
                        label = stringResource(R.string.screen_top),
                        value = state.topBrightness,
                        onValueChange = { vm.setBrightness(Screen.TOP, it) },
                        shape = ThorShapes.vertical(index++, count),
                    )
                }
                if (bottomOn) {
                    BrightnessSlider(
                        label = stringResource(R.string.screen_bottom),
                        value = state.bottomBrightness,
                        onValueChange = { vm.setBrightness(Screen.BOTTOM, it) },
                        shape = ThorShapes.vertical(index++, count),
                    )
                }
            }
            if (state.dual) {
                FooterText(stringResource(R.string.brightness_footer), Modifier.padding(top = 10.dp))
            }
        }

        val showRefresh = state.maxRefresh > DisplaysViewModel.STANDARD_REFRESH
        val showBottomRefresh = bottomOn && state.bottomRates.size > 1
        val refreshCount = (if (showRefresh) 1 else 0) + (if (showBottomRefresh) 1 else 0)
        if (refreshCount > 0) {
            LabeledGroup(
                label = stringResource(R.string.section_refresh),
                modifier = Modifier.paneSection(sections, Section.REFRESH),
            ) {
                var index = 0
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
        }

        if (state.dual) {
            LabeledGroup(
                label = stringResource(R.string.displays_two_screens),
                modifier = Modifier.paneSection(sections, Section.TWO_SCREENS),
            ) {
                ControllerFocusRow(
                    value = state.controllerFocus,
                    onChange = vm::setControllerFocus,
                    shape = ThorShapes.vertical(0, 6),
                )
                // With the bottom screen turning on for typing, the keyboard can go there while
                // it is off too.
                val keyboardUsable = bottomOn || keyboardWakes != 0
                SwitchRow(
                    title = stringResource(R.string.keyboard_bottom_title),
                    summary =
                        stringResource(
                            if (keyboardUsable) R.string.keyboard_bottom_summary
                            else R.string.keyboard_bottom_summary_off
                        ),
                    checked = keyboardOnBottom && keyboardUsable,
                    onCheckedChange = vm::setKeyboardOnBottom,
                    enabled = keyboardUsable,
                    shape = ThorShapes.vertical(1, 6),
                )
                SwitchRow(
                    title = stringResource(R.string.keyboard_wakes_title),
                    summary = stringResource(R.string.keyboard_wakes_summary),
                    checked = keyboardWakes != 0,
                    onCheckedChange = {
                        ThorSettings.putInt(
                            cr,
                            ThorSettings.KEYBOARD_WAKES_BOTTOM,
                            if (it) 1 else 0,
                        )
                    },
                    enabled = keyboardOnBottom,
                    shape = ThorShapes.vertical(2, 6),
                )
                SwitchRow(
                    title = stringResource(R.string.smart_focus_title),
                    summary = stringResource(R.string.smart_focus_summary),
                    checked = smartFocus != 0,
                    onCheckedChange = {
                        ThorSettings.putInt(cr, ThorSettings.SMART_FOCUS, if (it) 1 else 0)
                    },
                    shape = ThorShapes.vertical(3, 6),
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
                    shape = ThorShapes.vertical(4, 6),
                    onClick = {
                        opener.opened(OPENER_APP_SCREENS)
                        showAppScreens = true
                    },
                    modifier = Modifier.opener(opener, OPENER_APP_SCREENS),
                )
                ControlRow(
                    title = stringResource(R.string.bottom_nav_title),
                    summary = stringResource(R.string.bottom_nav_summary),
                    shape = ThorShapes.vertical(5, 6),
                ) {
                    SegmentedChoice(
                        options =
                            listOf(
                                Choice(0, stringResource(R.string.bottom_nav_buttons)),
                                Choice(1, stringResource(R.string.bottom_nav_gestures)),
                            ),
                        selected = bottomNav,
                        onSelect = { ThorSettings.putInt(cr, ThorSettings.BOTTOM_NAV, it) },
                    )
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().paneSection(sections, Section.BURN_IN)) {
            LabeledGroup(label = stringResource(R.string.section_burn_in)) {
                SwitchRow(
                    title = stringResource(R.string.pixel_shift_title),
                    summary = stringResource(R.string.pixel_shift_summary),
                    checked = pixelShift != 0,
                    onCheckedChange = {
                        ThorSettings.putInt(cr, ThorSettings.PIXEL_SHIFT, if (it) 1 else 0)
                    },
                    shape = ThorShapes.vertical(0, 2),
                )
                LinkRow(
                    title = stringResource(R.string.pixel_refresh_title),
                    summary = stringResource(R.string.pixel_refresh_summary),
                    shape = ThorShapes.vertical(1, 2),
                    onClick = { PixelRefreshActivity.start(context) },
                )
            }
            FooterText(stringResource(R.string.burn_in_footer), Modifier.padding(top = 10.dp))
        }

        val liveDisplay = remember { Intent(ACTION_LIVEDISPLAY) }
        val hasLiveDisplay = remember { isResolvable(context, liveDisplay) }
        val moreCount = if (hasLiveDisplay) 3 else 2
        LabeledGroup(
            label = stringResource(R.string.section_more),
            modifier = Modifier.paneSection(sections, Section.ORIENTATION),
        ) {
            SwitchRow(
                title = stringResource(R.string.force_landscape_title),
                summary = stringResource(R.string.force_landscape_summary),
                checked = forceLandscape,
                onCheckedChange = vm::setForceLandscape,
                shape = ThorShapes.vertical(0, moreCount),
            )
            SwitchRow(
                title = stringResource(R.string.lid_ignore_title),
                summary = stringResource(R.string.lid_ignore_summary),
                checked = lidIgnoreKeys != 0,
                onCheckedChange = {
                    ThorSettings.putInt(cr, ThorSettings.LID_IGNORE_KEYS, if (it) 1 else 0)
                },
                shape = ThorShapes.vertical(1, moreCount),
            )
            if (hasLiveDisplay) {
                LinkRow(
                    title = stringResource(R.string.livedisplay_title),
                    summary = stringResource(R.string.livedisplay_summary),
                    shape = ThorShapes.vertical(2, moreCount),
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
private fun BrightnessSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    shape: Shape,
) {
    ThorSlider(
        label = label,
        value = value,
        onValueChange = onValueChange,
        valueText = stringResource(R.string.percent, value.roundToInt()),
        valueRange = 0f..100f,
        shape = shape,
    )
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
