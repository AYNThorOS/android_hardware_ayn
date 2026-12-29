/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.lineageos.internal.util.ControllerUtils
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.joystick.CalibrationActivity
import org.thoros.center.ui.Labels
import org.thoros.center.ui.Section
import org.thoros.center.ui.TabHints
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.InfoRow
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneScaffold
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RestoreFocus
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.ThorDialog
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.opener
import org.thoros.center.ui.components.paneSection
import org.thoros.center.ui.components.rememberOpener
import org.thoros.center.vm.ControlsViewModel

/** A row of the Buttons group; [page] is the sub-page it opens (null: another app). */
private class LinkSpec(
    val page: ControlsPage?,
    val title: String,
    val summary: String,
    val onClick: () -> Unit,
)

/** The sub-pages and dialogs of the Controls tab. */
private enum class ControlsPage {
    AYN_BUTTON,
    SHORTCUTS,
    HOME_IN_GAMES,
    IGNORE,
    GYRO,
    MOUSE,
}

private val IGNORE_LABELS =
    listOf(
        R.string.ignore_mask_none,
        R.string.ignore_mask_all,
        R.string.ignore_mask_buttons,
        R.string.ignore_mask_triggers,
        R.string.ignore_mask_sticks,
        R.string.ignore_mask_triggers_sticks,
    )

private val THRESHOLD_LABELS =
    listOf(
        R.string.threshold_quarter to R.string.threshold_quarter_description,
        R.string.threshold_half to R.string.threshold_half_description,
        R.string.threshold_three_quarters to R.string.threshold_three_quarters_description,
        R.string.threshold_full to R.string.threshold_full_description,
    )

private val RUMBLE_LABELS =
    listOf(R.string.rumble_off, R.string.rumble_light, R.string.rumble_medium, R.string.rumble_full)

/**
 * Controls: the controller, the buttons (AYN button, button shortcuts, remapping), the sticks,
 * and the stick lights, as sections.
 */
@Composable
fun ControlsTab(sections: SectionState) {
    val vm: ControlsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = context.resources
    var page by rememberSaveable { mutableStateOf<ControlsPage?>(null) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    val chordsEnabled by
        remember { ThorSettings.intFlow(context.contentResolver, ThorSettings.AYN_CHORDS_ENABLED, 1) }
            .collectAsStateWithLifecycle(1)
    val opener = rememberOpener()

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    fun openPage(target: ControlsPage) {
        opener.opened(target)
        page = target
    }

    when (page) {
        ControlsPage.AYN_BUTTON -> {
            AynButtonPage(
                press = state.aynPress,
                longPress = state.aynLongPress,
                doublePress = state.aynDoublePress,
                onChange = vm::setAynAction,
                onBack = { page = null },
            )
            return
        }
        ControlsPage.SHORTCUTS -> {
            AynShortcutsPage(layout = state.layout, onBack = { page = null })
            return
        }
        ControlsPage.HOME_IN_GAMES -> {
            HomeInGamesPage(onBack = { page = null })
            return
        }
        ControlsPage.GYRO -> {
            GyroAimPage(onBack = { page = null })
            return
        }
        ControlsPage.MOUSE -> {
            MouseModePage(onBack = { page = null })
            return
        }
        ControlsPage.IGNORE -> {
            ChoicePage(
                title = stringResource(R.string.ignore_title),
                options =
                    ControlsViewModel.IGNORE_MASKS.mapIndexed { i, mask ->
                        Choice(mask, stringResource(IGNORE_LABELS[i]))
                    },
                selected = state.ignoreMask,
                onSelect = vm::setIgnoreMask,
                onBack = { page = null },
            )
            return
        }
        null -> {}
    }

    TabHints(sections)
    RestoreFocus(opener)
    PaneScaffold(sections.scroll) {
        val gamepad = state.available == true

        val segments =
            gamepad &&
                (state.layout != null ||
                    state.triggerMode != null ||
                    state.threshold != null ||
                    state.reportIntervalUs != null ||
                    state.rumble != null)
        if (segments) {
            val rowCount =
                listOfNotNull(
                        state.layout,
                        state.triggerMode,
                        state.threshold,
                        state.reportIntervalUs,
                        state.rumble,
                    )
                    .size
            LabeledGroup(
                label = stringResource(R.string.gamepad_title),
                modifier = Modifier.paneSection(sections, Section.CONTROLLER),
            ) {
                var row = 0
                state.layout?.let { layout ->
                    ControlRow(
                        shape = ThorShapes.vertical(row++, rowCount),
                        title = stringResource(R.string.layout_title),
                        summary =
                            stringResource(
                                when (layout) {
                                    ControlsViewModel.LAYOUT_NINTENDO ->
                                        R.string.layout_summary_nintendo
                                    ControlsViewModel.LAYOUT_SWITCH ->
                                        R.string.layout_summary_switch
                                    else -> R.string.layout_summary_xbox
                                }
                            ),
                    ) {
                        SegmentedChoice(
                            options =
                                listOf(
                                    Choice(
                                        ControlsViewModel.LAYOUT_XBOX,
                                        stringResource(R.string.layout_xbox),
                                    ),
                                    Choice(
                                        ControlsViewModel.LAYOUT_NINTENDO,
                                        stringResource(R.string.layout_nintendo),
                                    ),
                                    Choice(
                                        ControlsViewModel.LAYOUT_SWITCH,
                                        stringResource(R.string.layout_switch),
                                    ),
                                ),
                            selected = layout,
                            onSelect = vm::setLayout,
                        )
                    }
                }
                state.triggerMode?.let { mode ->
                    ControlRow(
                        shape = ThorShapes.vertical(row++, rowCount),
                        title = stringResource(R.string.trigger_mode_title),
                        summary = stringResource(R.string.trigger_mode_summary),
                    ) {
                        SegmentedChoice(
                            options =
                                listOf(
                                    Choice(
                                        ControlsViewModel.TRIGGER_BOTH,
                                        stringResource(R.string.trigger_mode_both),
                                    ),
                                    Choice(
                                        ControlsViewModel.TRIGGER_ANALOG,
                                        stringResource(R.string.trigger_mode_analog),
                                    ),
                                    Choice(
                                        ControlsViewModel.TRIGGER_DIGITAL,
                                        stringResource(R.string.trigger_mode_digital),
                                    ),
                                ),
                            selected = mode,
                            onSelect = vm::setTriggerMode,
                        )
                    }
                }
                state.threshold?.let { threshold ->
                    ControlRow(
                        shape = ThorShapes.vertical(row++, rowCount),
                        title = stringResource(R.string.threshold_title),
                        summary = stringResource(R.string.threshold_summary),
                        enabled = state.triggerMode != ControlsViewModel.TRIGGER_ANALOG,
                    ) {
                        SegmentedChoice(
                            options =
                                ControlsViewModel.THRESHOLDS.mapIndexed { i, value ->
                                    Choice(
                                        value,
                                        stringResource(THRESHOLD_LABELS[i].first),
                                        stringResource(THRESHOLD_LABELS[i].second),
                                    )
                                },
                            selected = threshold,
                            onSelect = vm::setThreshold,
                            enabled = state.triggerMode != ControlsViewModel.TRIGGER_ANALOG,
                        )
                    }
                }
                state.reportIntervalUs?.let { interval ->
                    ControlRow(
                        shape = ThorShapes.vertical(row++, rowCount),
                        title = stringResource(R.string.polling_rate_title),
                        summary = stringResource(R.string.polling_rate_summary),
                    ) {
                        SegmentedChoice(
                            options =
                                ControlsViewModel.REPORT_INTERVALS.map { us ->
                                    Choice(
                                        us,
                                        stringResource(R.string.polling_rate_hz, 1_000_000 / us),
                                    )
                                },
                            selected = interval,
                            onSelect = vm::setReportInterval,
                        )
                    }
                }
                state.rumble?.let { rumble ->
                    ControlRow(
                        shape = ThorShapes.vertical(row++, rowCount),
                        title = stringResource(R.string.rumble_title),
                        summary = stringResource(R.string.rumble_summary),
                    ) {
                        SegmentedChoice(
                            options =
                                ControlsViewModel.RUMBLE_LEVELS.mapIndexed { i, percent ->
                                    Choice(percent, stringResource(RUMBLE_LABELS[i]))
                                },
                            // A value set elsewhere (e.g. sysfs) selects the nearest level.
                            selected =
                                ControlsViewModel.RUMBLE_LEVELS.minBy { kotlin.math.abs(it - rumble) },
                            onSelect = vm::setRumble,
                        )
                    }
                }
            }
        }

        // Buttons: the AYN button works without the gamepad HAL (it's a key handler).
        val buttonRows = mutableListOf<LinkSpec>()
        val aynParts =
            mutableListOf(
                res.getString(
                    if (state.aynPress == ThorSettings.AYN_PRESS_THOR_CENTER) {
                        R.string.ayn_button_press_center
                    } else {
                        R.string.ayn_button_press_panel
                    }
                ),
                res.getString(
                    R.string.ayn_button_hold,
                    res.getString(Labels.aynAction(state.aynLongPress)),
                ),
            )
        if (state.aynDoublePress != ThorSettings.AYN_ACTION_NONE) {
            aynParts +=
                res.getString(
                    R.string.ayn_button_double,
                    res.getString(Labels.aynAction(state.aynDoublePress)),
                )
        }
        buttonRows +=
            LinkSpec(
                ControlsPage.AYN_BUTTON,
                res.getString(R.string.ayn_button_title),
                joinSummary(res, aynParts),
            ) {
                openPage(ControlsPage.AYN_BUTTON)
            }
        buttonRows +=
            LinkSpec(
                ControlsPage.SHORTCUTS,
                res.getString(R.string.ayn_shortcuts_title),
                res.getString(
                    if (chordsEnabled != 0) R.string.ayn_shortcuts_summary_on
                    else R.string.ayn_shortcuts_summary_off
                ),
            ) {
                openPage(ControlsPage.SHORTCUTS)
            }
        buttonRows +=
            LinkSpec(
                ControlsPage.HOME_IN_GAMES,
                res.getString(R.string.home_in_games_title),
                homeInGamesSummary(),
            ) {
                openPage(ControlsPage.HOME_IN_GAMES)
            }
        if (gamepad) {
            buttonRows +=
                LinkSpec(
                    null,
                    res.getString(R.string.remap_title),
                    res.getString(R.string.remap_summary),
                ) {
                    ControllerUtils.launchControllerRemapping(
                        context,
                        ControllerFocus.descriptor(context),
                        context.getString(R.string.builtin_controller),
                    )
                }
        }
        LabeledGroup(
            label = stringResource(R.string.buttons_title),
            modifier = Modifier.paneSection(sections, Section.BUTTONS),
        ) {
            buttonRows.forEachIndexed { i, row ->
                LinkRow(
                    title = row.title,
                    summary = row.summary,
                    shape = ThorShapes.vertical(i, buttonRows.size),
                    onClick = row.onClick,
                    external = row.page == null,
                    modifier = row.page?.let { Modifier.opener(opener, it) } ?: Modifier,
                )
            }
        }

        if (gamepad) {
            val ignoreIndex = ControlsViewModel.IGNORE_MASKS.indexOf(state.ignoreMask)
            val hasIgnore = state.ignoreMask != null
            // Calibrate, ignore, gyro aiming, mouse mode, firmware, diagnostics.
            val count = (if (hasIgnore) 4 else 3) + (if (state.firmware != null) 1 else 0) + 1
            val gyroSummary = gyroSummary()
            val mouseSummary = mouseSummary()
            LabeledGroup(
                label = stringResource(R.string.sticks_title),
                modifier = Modifier.paneSection(sections, Section.STICKS),
            ) {
                LinkRow(
                    title = stringResource(R.string.calibrate_title),
                    summary =
                        stringResource(
                            if (state.calibrated == false) R.string.calibrate_summary_needed
                            else R.string.calibrate_summary
                        ),
                    shape = ThorShapes.vertical(0, count),
                    onClick = {
                        context.startActivity(Intent(context, CalibrationActivity::class.java))
                    },
                )
                if (hasIgnore) {
                    LinkRow(
                        title = stringResource(R.string.ignore_title),
                        summary =
                            stringResource(
                                R.string.ignore_summary,
                                stringResource(
                                    IGNORE_LABELS.getOrElse(ignoreIndex) {
                                        R.string.ignore_mask_custom
                                    }
                                ),
                            ),
                        shape = ThorShapes.vertical(1, count),
                        onClick = { openPage(ControlsPage.IGNORE) },
                        modifier = Modifier.opener(opener, ControlsPage.IGNORE),
                    )
                }
                val modeRow = if (hasIgnore) 2 else 1
                LinkRow(
                    title = stringResource(R.string.gyro_title),
                    summary = gyroSummary,
                    shape = ThorShapes.vertical(modeRow, count),
                    onClick = { openPage(ControlsPage.GYRO) },
                    modifier = Modifier.opener(opener, ControlsPage.GYRO),
                )
                LinkRow(
                    title = stringResource(R.string.mouse_title),
                    summary = mouseSummary,
                    shape = ThorShapes.vertical(modeRow + 1, count),
                    onClick = { openPage(ControlsPage.MOUSE) },
                    modifier = Modifier.opener(opener, ControlsPage.MOUSE),
                )
                state.firmware?.let {
                    InfoRow(
                        title = stringResource(R.string.firmware_title),
                        summary = null,
                        value = it,
                        shape = ThorShapes.vertical(count - 2, count),
                    )
                }
                LinkRow(
                    title = stringResource(R.string.diagnostics_title),
                    summary = stringResource(R.string.diagnostics_summary),
                    shape = ThorShapes.vertical(count - 1, count),
                    onClick = {
                        vm.loadDiagnostics()
                        diagnostics = true
                    },
                )
            }
        }

        LightingSection(Modifier.paneSection(sections, Section.LIGHTING))
    }

    if (diagnostics) {
        DiagnosticsDialog(
            text = state.diagnostics,
            onDismiss = {
                diagnostics = false
                vm.clearDiagnostics()
            },
        )
    }
}

@Composable
private fun DiagnosticsDialog(text: String?, onDismiss: () -> Unit) {
    ThorDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.diagnostics_title),
        buttons = { PillButton(text = stringResource(R.string.dialog_done), onClick = onDismiss) },
    ) {
        Text(
            text = text.orEmpty(),
            fontFamily = FontFamily.Monospace,
            style = ThorType.Label.copy(fontFamily = FontFamily.Monospace),
            color = ThorColors.Ink,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** What the AYN button does: more choices than a dialog holds, so a page. */
@Composable
private fun AynButtonPage(
    press: Int,
    longPress: Int,
    doublePress: Int,
    onChange: (String, Int) -> Unit,
    onBack: () -> Unit,
) {
    SubPage(
        title = stringResource(R.string.ayn_button_title),
        onBack = onBack,
        hints = pageHints(),
    ) {
        FooterText(stringResource(R.string.ayn_button_dialog_press))
        val presses =
            listOf(
                ThorSettings.AYN_PRESS_QUICK_PANEL to R.string.ayn_press_quick_panel,
                ThorSettings.AYN_PRESS_THOR_CENTER to R.string.ayn_press_thor_center,
            )
        LabeledGroup(
            label = stringResource(R.string.ayn_button_press_title),
            modifier = Modifier.selectableGroup(),
        ) {
            presses.forEachIndexed { i, (value, label) ->
                SelectRow(
                    title = stringResource(label),
                    selected = value == press,
                    onClick = { onChange(ThorSettings.AYN_BUTTON_PRESS, value) },
                    shape = ThorShapes.vertical(i, presses.size),
                )
            }
        }
        LabeledGroup(
            label = stringResource(R.string.ayn_button_hold_title),
            modifier = Modifier.selectableGroup(),
        ) {
            ThorSettings.AYN_ACTIONS.forEachIndexed { i, action ->
                SelectRow(
                    title = stringResource(Labels.aynAction(action)),
                    selected = action == longPress,
                    onClick = { onChange(ThorSettings.AYN_BUTTON_LONG_PRESS, action) },
                    shape = ThorShapes.vertical(i, ThorSettings.AYN_ACTIONS.size),
                )
            }
        }
        LabeledGroup(
            label = stringResource(R.string.ayn_button_double_title),
            modifier = Modifier.selectableGroup(),
        ) {
            ThorSettings.AYN_ACTIONS.forEachIndexed { i, action ->
                SelectRow(
                    title = stringResource(Labels.aynAction(action)),
                    selected = action == doublePress,
                    onClick = { onChange(ThorSettings.AYN_BUTTON_DOUBLE_PRESS, action) },
                    shape = ThorShapes.vertical(i, ThorSettings.AYN_ACTIONS.size),
                )
            }
        }
    }
}
