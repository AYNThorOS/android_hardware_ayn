/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.thoros.center.R
import org.thoros.center.joystick.components.StickVisualizer
import org.thoros.center.joystick.components.TriggerVisualizer
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

@Composable
fun CalibrationPhaseScreen(phase: CalibrationPhase, state: CalibrationUiState, onNext: () -> Unit) {
    val sample = state.currentSample
    val leftStick = stringResource(R.string.lights_left_stick)
    val rightStick = stringResource(R.string.lights_right_stick)
    val leftTrigger = stringResource(R.string.calibration_left_trigger)
    val rightTrigger = stringResource(R.string.calibration_right_trigger)

    val title =
        when (phase) {
            CalibrationPhase.Center -> stringResource(R.string.calibration_phase_center_title)
            CalibrationPhase.RangeLeft ->
                stringResource(R.string.calibration_phase_range_left_title)
            CalibrationPhase.RangeRight ->
                stringResource(R.string.calibration_phase_range_right_title)
            CalibrationPhase.DeadzoneLeft ->
                stringResource(R.string.calibration_phase_deadzone_left_title)
            CalibrationPhase.DeadzoneRight ->
                stringResource(R.string.calibration_phase_deadzone_right_title)
            CalibrationPhase.TriggerRest ->
                stringResource(R.string.calibration_phase_trigger_rest_title)
            CalibrationPhase.TriggerPress ->
                stringResource(R.string.calibration_phase_trigger_press_title)
            else -> ""
        }

    val description =
        when (phase) {
            CalibrationPhase.Center -> stringResource(R.string.calibration_phase_center_desc)
            CalibrationPhase.RangeLeft -> stringResource(R.string.calibration_phase_range_left_desc)
            CalibrationPhase.RangeRight ->
                stringResource(R.string.calibration_phase_range_right_desc)
            CalibrationPhase.DeadzoneLeft ->
                stringResource(R.string.calibration_phase_deadzone_left_desc)
            CalibrationPhase.DeadzoneRight ->
                stringResource(R.string.calibration_phase_deadzone_right_desc)
            CalibrationPhase.TriggerRest ->
                stringResource(R.string.calibration_phase_trigger_rest_desc)
            CalibrationPhase.TriggerPress ->
                stringResource(R.string.calibration_phase_trigger_press_desc)
            else -> ""
        }

    // The sticks are busy during calibration: move focus to Next once it can be pressed.
    val next = remember { FocusRequester() }
    LaunchedEffect(state.readyToAdvance) { if (state.readyToAdvance) next.requestFocus() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (sample != null) {
            when (phase) {
                CalibrationPhase.Center ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StickVisualizer(
                            x = JoystickMapping.normalizeAxis(sample.leftX),
                            y = JoystickMapping.normalizeAxis(sample.leftY),
                            label = leftStick,
                        )
                        StickVisualizer(
                            x = JoystickMapping.normalizeAxis(sample.rightX),
                            y = JoystickMapping.normalizeAxis(sample.rightY),
                            label = rightStick,
                        )
                    }
                CalibrationPhase.RangeLeft,
                CalibrationPhase.DeadzoneLeft ->
                    StickVisualizer(
                        x = JoystickMapping.normalizeAxis(sample.leftX),
                        y = JoystickMapping.normalizeAxis(sample.leftY),
                        label = leftStick,
                    )
                CalibrationPhase.RangeRight,
                CalibrationPhase.DeadzoneRight ->
                    StickVisualizer(
                        x = JoystickMapping.normalizeAxis(sample.rightX),
                        y = JoystickMapping.normalizeAxis(sample.rightY),
                        label = rightStick,
                    )
                CalibrationPhase.TriggerRest,
                CalibrationPhase.TriggerPress ->
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        TriggerVisualizer(
                            value = JoystickMapping.normalizeTrigger(sample.leftTrigger),
                            label = leftTrigger,
                        )
                        TriggerVisualizer(
                            value = JoystickMapping.normalizeTrigger(sample.rightTrigger),
                            label = rightTrigger,
                        )
                    }
                else -> {}
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onNext,
            enabled = state.readyToAdvance,
            modifier =
                Modifier.focusRing(ThorShapes.Pill).focusRequester(next).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
        ) {
            Text(stringResource(R.string.calibration_next))
        }
    }
}
