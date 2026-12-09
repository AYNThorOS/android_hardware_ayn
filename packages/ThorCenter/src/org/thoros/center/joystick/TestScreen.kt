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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.thoros.center.R
import org.thoros.center.joystick.components.StickVisualizer
import org.thoros.center.joystick.components.TriggerVisualizer
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

@Composable
fun TestScreen(state: CalibrationUiState, onAccept: () -> Unit, onRetry: () -> Unit) {
    val accept = remember { FocusRequester() }
    LaunchedEffect(Unit) { accept.requestFocus() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.calibration_test_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.calibration_test_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))

        CalibrationTestVisuals(state = state)

        Spacer(modifier = Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = onRetry,
                enabled = !state.saving,
                modifier = Modifier.focusRing(ThorShapes.Pill),
            ) {
                Text(stringResource(R.string.calibration_retry))
            }
            Button(
                onClick = onAccept,
                enabled = !state.saving,
                modifier = Modifier.focusRing(ThorShapes.Pill).focusRequester(accept),
            ) {
                Text(stringResource(R.string.calibration_accept))
            }
        }
    }
}

/** The sticks and triggers before and after the new calibration, side by side. */
@Composable
fun CalibrationTestVisuals(state: CalibrationUiState) {
    val leftStick = stringResource(R.string.lights_left_stick)
    val rightStick = stringResource(R.string.lights_right_stick)
    val leftTrigger = stringResource(R.string.calibration_left_trigger)
    val rightTrigger = stringResource(R.string.calibration_right_trigger)

    // Before and after side by side, so both fit on the bottom screen in landscape.
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        StickPair(
            title = stringResource(R.string.calibration_test_before),
            left = state.rawLeftX to state.rawLeftY,
            right = state.rawRightX to state.rawRightY,
            triggers = state.rawLeftTrigger to state.rawRightTrigger,
            leftLabel = leftStick,
            rightLabel = rightStick,
            leftTriggerLabel = leftTrigger,
            rightTriggerLabel = rightTrigger,
        )
        StickPair(
            title = stringResource(R.string.calibration_test_after),
            left = state.mappedLeftX to state.mappedLeftY,
            right = state.mappedRightX to state.mappedRightY,
            triggers = state.mappedLeftTrigger to state.mappedRightTrigger,
            leftLabel = leftStick,
            rightLabel = rightStick,
            leftTriggerLabel = leftTrigger,
            rightTriggerLabel = rightTrigger,
        )
    }
}

@Composable
private fun StickPair(
    title: String,
    left: Pair<Float, Float>,
    right: Pair<Float, Float>,
    triggers: Pair<Float, Float>,
    leftLabel: String,
    rightLabel: String,
    leftTriggerLabel: String,
    rightTriggerLabel: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StickVisualizer(
                x = left.first,
                y = left.second,
                label = leftLabel,
                modifier = Modifier.size(104.dp),
            )
            StickVisualizer(
                x = right.first,
                y = right.second,
                label = rightLabel,
                modifier = Modifier.size(104.dp),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TriggerVisualizer(
                value = triggers.first,
                label = leftTriggerLabel,
                modifier = Modifier.width(104.dp),
            )
            TriggerVisualizer(
                value = triggers.second,
                label = rightTriggerLabel,
                modifier = Modifier.width(104.dp),
            )
        }
    }
}
