/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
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

/** Widest a stick plot gets; the row is 4 of them and its gaps. */
private val MAX_PLOT = 104.dp
private val MIN_PLOT = 48.dp

/**
 * The sticks and triggers before and after the new calibration, side by side so both can be
 * compared while moving. The plots scale with the width they get: the setup wizard's card is
 * much narrower than Thor Center's full screen.
 */
@Composable
fun CalibrationTestVisuals(state: CalibrationUiState) {
    val leftStick = stringResource(R.string.lights_left_stick)
    val rightStick = stringResource(R.string.lights_right_stick)

    BoxWithConstraints {
        val roomy = maxWidth >= MAX_PLOT * 4 + 32.dp + 12.dp * 2
        val between = if (roomy) 32.dp else 16.dp
        val within = if (roomy) 12.dp else 8.dp
        val plot = ((maxWidth - between - within * 2) / 4).coerceIn(MIN_PLOT, MAX_PLOT)
        // Full names only where a bar is wide enough to hold them.
        val leftTrigger =
            stringResource(
                if (plot >= MAX_PLOT) R.string.calibration_left_trigger
                else R.string.calibration_left_trigger_short
            )
        val rightTrigger =
            stringResource(
                if (plot >= MAX_PLOT) R.string.calibration_right_trigger
                else R.string.calibration_right_trigger_short
            )
        Row(horizontalArrangement = Arrangement.spacedBy(between)) {
            StickPair(
                title = stringResource(R.string.calibration_test_before),
                left = state.rawLeftX to state.rawLeftY,
                right = state.rawRightX to state.rawRightY,
                triggers = state.rawLeftTrigger to state.rawRightTrigger,
                leftLabel = leftStick,
                rightLabel = rightStick,
                leftTriggerLabel = leftTrigger,
                rightTriggerLabel = rightTrigger,
                plot = plot,
                gap = within,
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
                plot = plot,
                gap = within,
            )
        }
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
    plot: Dp,
    gap: Dp,
) {
    Column(
        modifier = Modifier.width(plot * 2 + gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StickVisualizer(
                x = left.first,
                y = left.second,
                label = leftLabel,
                modifier = Modifier.size(plot),
            )
            StickVisualizer(
                x = right.first,
                y = right.second,
                label = rightLabel,
                modifier = Modifier.size(plot),
            )
        }
        Spacer(modifier = Modifier.height(gap))
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            TriggerVisualizer(
                value = triggers.first,
                label = leftTriggerLabel,
                modifier = Modifier.width(plot),
            )
            TriggerVisualizer(
                value = triggers.second,
                label = rightTriggerLabel,
                modifier = Modifier.width(plot),
            )
        }
    }
}
