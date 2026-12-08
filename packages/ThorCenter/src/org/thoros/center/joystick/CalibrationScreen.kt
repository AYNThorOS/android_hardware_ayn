/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.thoros.center.R

@Composable
fun CalibrationScreen(viewModel: CalibrationViewModel, onFinish: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val phase = state.phase) {
            CalibrationPhase.Intro ->
                PhaseIntroScreen(onStart = { viewModel.startCalibration() }, onCancel = onFinish)

            CalibrationPhase.Center,
            CalibrationPhase.RangeLeft,
            CalibrationPhase.RangeRight,
            CalibrationPhase.DeadzoneLeft,
            CalibrationPhase.DeadzoneRight,
            CalibrationPhase.TriggerRest,
            CalibrationPhase.TriggerPress ->
                CalibrationPhaseScreen(
                    phase = phase,
                    state = state,
                    onNext = { viewModel.advancePhase() },
                )

            CalibrationPhase.Test ->
                TestScreen(
                    state = state,
                    onAccept = {
                        viewModel.acceptCalibration { ok ->
                            if (ok) {
                                onFinish()
                            } else {
                                Toast.makeText(context, R.string.error_apply, Toast.LENGTH_SHORT)
                                    .show()
                                viewModel.retryCalibration()
                            }
                        }
                    },
                    onRetry = { viewModel.retryCalibration() },
                )
        }
    }
}
