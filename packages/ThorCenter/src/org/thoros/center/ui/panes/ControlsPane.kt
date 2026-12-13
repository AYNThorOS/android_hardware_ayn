/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.lineageos.internal.util.ControllerUtils
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.joystick.CalibrationActivity
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.ControlRow
import org.thoros.center.ui.components.InfoRow
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing
import org.thoros.center.vm.ControlsViewModel

private class LinkSpec(val title: String, val summary: String, val onClick: () -> Unit)

private enum class ControlsDialog {
    AYN_BUTTON,
    IGNORE,
    DIAGNOSTICS,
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

@Composable
fun ControlsPane() {
    val vm: ControlsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = context.resources
    var dialog by rememberSaveable { mutableStateOf<ControlsDialog?>(null) }
    val chordsEnabled by
        remember { ThorSettings.intFlow(context.contentResolver, ThorSettings.AYN_CHORDS_ENABLED, 1) }
            .collectAsStateWithLifecycle(1)

    var showShortcuts by rememberSaveable { mutableStateOf(false) }
    // Kept while the shortcuts page is shown, so Back returns to the same place.
    val scroll = rememberScrollState()

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    BackHandler(enabled = showShortcuts) { showShortcuts = false }
    if (showShortcuts) {
        AynShortcutsPage(layout = state.layout, onBack = { showShortcuts = false })
        return
    }

    PaneScaffold(scrollState = scroll) {
        PaneHeader(title = stringResource(R.string.pane_controls))
        val gamepad = state.available == true

        val segments =
            gamepad &&
                (state.layout != null ||
                    state.triggerMode != null ||
                    state.threshold != null ||
                    state.reportIntervalUs != null ||
                    state.rumble != null)
        if (segments) {
            ThorCard(title = stringResource(R.string.gamepad_title)) {
                state.layout?.let { layout ->
                    ControlRow(
                        title = stringResource(R.string.layout_title),
                        summary =
                            stringResource(
                                if (layout == ControlsViewModel.LAYOUT_NINTENDO) {
                                    R.string.layout_summary_nintendo
                                } else {
                                    R.string.layout_summary_xbox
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
                                ),
                            selected = layout,
                            onSelect = vm::setLayout,
                        )
                    }
                }
                state.triggerMode?.let { mode ->
                    ControlRow(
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
            LinkSpec(res.getString(R.string.ayn_button_title), joinSummary(res, aynParts)) {
                dialog = ControlsDialog.AYN_BUTTON
            }
        buttonRows +=
            LinkSpec(
                res.getString(R.string.ayn_shortcuts_title),
                res.getString(
                    if (chordsEnabled != 0) R.string.ayn_shortcuts_summary_on
                    else R.string.ayn_shortcuts_summary_off
                ),
            ) {
                showShortcuts = true
            }
        if (gamepad) {
            buttonRows +=
                LinkSpec(
                    res.getString(R.string.remap_title),
                    res.getString(R.string.remap_summary),
                ) {
                    ControllerUtils.launchControllerRemapping(
                        context,
                        context.getString(R.string.config_controller_descriptor),
                        context.getString(R.string.builtin_controller),
                    )
                }
        }
        RowGroup {
            SectionTitle(stringResource(R.string.buttons_title))
            buttonRows.forEachIndexed { i, row ->
                LinkRow(
                    title = row.title,
                    summary = row.summary,
                    shape = ThorShapes.vertical(i, buttonRows.size),
                    onClick = row.onClick,
                )
            }
        }

        if (gamepad) {
            val ignoreIndex = ControlsViewModel.IGNORE_MASKS.indexOf(state.ignoreMask)
            val hasIgnore = state.ignoreMask != null
            val count = if (hasIgnore) 2 else 1
            RowGroup {
                SectionTitle(stringResource(R.string.sticks_title))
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
                        onClick = { dialog = ControlsDialog.IGNORE },
                    )
                }
            }
            RowGroup {
                state.firmware?.let {
                    InfoRow(
                        title = stringResource(R.string.firmware_title),
                        summary = it,
                        shape = ThorShapes.vertical(0, 2),
                    )
                }
                LinkRow(
                    title = stringResource(R.string.diagnostics_title),
                    summary = stringResource(R.string.diagnostics_summary),
                    shape =
                        if (state.firmware != null) ThorShapes.vertical(1, 2) else ThorShapes.Card,
                    onClick = {
                        vm.loadDiagnostics()
                        dialog = ControlsDialog.DIAGNOSTICS
                    },
                )
            }
        }
    }

    when (dialog) {
        ControlsDialog.AYN_BUTTON ->
            AynButtonDialog(
                press = state.aynPress,
                longPress = state.aynLongPress,
                doublePress = state.aynDoublePress,
                onChange = vm::setAynAction,
                onDismiss = { dialog = null },
            )
        ControlsDialog.IGNORE ->
            ChoiceDialog(
                title = stringResource(R.string.ignore_title),
                options =
                    ControlsViewModel.IGNORE_MASKS.mapIndexed { i, mask ->
                        Choice(mask, stringResource(IGNORE_LABELS[i]))
                    },
                selected = state.ignoreMask,
                onSelect = vm::setIgnoreMask,
                onDismiss = { dialog = null },
            )
        ControlsDialog.DIAGNOSTICS ->
            DiagnosticsDialog(
                text = state.diagnostics,
                onDismiss = {
                    dialog = null
                    vm.clearDiagnostics()
                },
            )
        null -> {}
    }
}

@Composable
private fun DiagnosticsDialog(text: String?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.diagnostics_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = text.orEmpty(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(ThorShapes.Pill)) {
                Text(stringResource(R.string.dialog_done))
            }
        },
    )
}

@Composable
private fun AynButtonDialog(
    press: Int,
    longPress: Int,
    doublePress: Int,
    onChange: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ayn_button_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.ayn_button_dialog_press))
                DialogHeading(stringResource(R.string.ayn_button_press_title))
                Column(modifier = Modifier.selectableGroup()) {
                    listOf(
                            ThorSettings.AYN_PRESS_QUICK_PANEL to R.string.ayn_press_quick_panel,
                            ThorSettings.AYN_PRESS_THOR_CENTER to R.string.ayn_press_thor_center,
                        )
                        .forEach { (value, label) ->
                            RadioOption(stringResource(label), value == press) {
                                onChange(ThorSettings.AYN_BUTTON_PRESS, value)
                            }
                        }
                }
                DialogHeading(stringResource(R.string.ayn_button_hold_title))
                Column(modifier = Modifier.selectableGroup()) {
                    ThorSettings.AYN_ACTIONS.forEach { action ->
                        RadioOption(stringResource(Labels.aynAction(action)), action == longPress) {
                            onChange(ThorSettings.AYN_BUTTON_LONG_PRESS, action)
                        }
                    }
                }
                DialogHeading(stringResource(R.string.ayn_button_double_title))
                Column(modifier = Modifier.selectableGroup()) {
                    ThorSettings.AYN_ACTIONS.forEach { action ->
                        RadioOption(
                            stringResource(Labels.aynAction(action)),
                            action == doublePress,
                        ) {
                            onChange(ThorSettings.AYN_BUTTON_DOUBLE_PRESS, action)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRing(ThorShapes.Pill)) {
                Text(stringResource(R.string.dialog_done))
            }
        },
    )
}
