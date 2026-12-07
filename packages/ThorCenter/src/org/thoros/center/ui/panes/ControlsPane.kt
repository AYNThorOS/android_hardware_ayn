/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
    M1,
    M2,
    IGNORE,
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

@Composable
fun ControlsPane() {
    val vm: ControlsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val res = context.resources
    var dialog by rememberSaveable { mutableStateOf<ControlsDialog?>(null) }

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(title = stringResource(R.string.pane_controls))
        val gamepad = state.available == true

        val segments =
            gamepad &&
                (state.layout != null || state.triggerMode != null || state.threshold != null)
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
            }
        }

        // Buttons: the AYN button works without the gamepad HAL (it's a key handler).
        val buttonRows = mutableListOf<LinkSpec>()
        val aynParts =
            mutableListOf(
                res.getString(R.string.ayn_button_press),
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
        val canMap = gamepad && state.mappable.isNotEmpty()
        state.m1
            ?.takeIf { canMap }
            ?.let {
                buttonRows +=
                    LinkSpec(res.getString(R.string.m1_title), Labels.mappable(res, it)) {
                        dialog = ControlsDialog.M1
                    }
            }
        state.m2
            ?.takeIf { canMap }
            ?.let {
                buttonRows +=
                    LinkSpec(res.getString(R.string.m2_title), Labels.mappable(res, it)) {
                        dialog = ControlsDialog.M2
                    }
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
                    summary = stringResource(R.string.calibrate_summary),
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
            state.firmware?.let {
                InfoRow(
                    title = stringResource(R.string.firmware_title),
                    summary = it,
                    shape = ThorShapes.Card,
                )
            }
        }
    }

    when (dialog) {
        ControlsDialog.AYN_BUTTON ->
            AynButtonDialog(
                longPress = state.aynLongPress,
                doublePress = state.aynDoublePress,
                onChange = vm::setAynAction,
                onDismiss = { dialog = null },
            )
        ControlsDialog.M1,
        ControlsDialog.M2 -> {
            val button =
                if (dialog == ControlsDialog.M1) ControlsViewModel.M1 else ControlsViewModel.M2
            ChoiceDialog(
                title =
                    stringResource(
                        if (button == ControlsViewModel.M1) R.string.m1_title else R.string.m2_title
                    ),
                options = state.mappable.map { Choice(it, Labels.mappable(res, it)) },
                selected = if (button == ControlsViewModel.M1) state.m1 else state.m2,
                onSelect = { vm.setMButton(button, it) },
                onDismiss = { dialog = null },
            )
        }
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
        null -> {}
    }
}

@Composable
private fun AynButtonDialog(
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
