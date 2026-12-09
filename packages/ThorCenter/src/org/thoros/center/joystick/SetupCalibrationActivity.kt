/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.setupcompat.template.FooterBarMixin
import com.google.android.setupcompat.template.FooterButton
import com.google.android.setupcompat.util.ResultCodes
import com.google.android.setupdesign.GlifLayout
import com.google.android.setupdesign.transition.TransitionHelper
import com.google.android.setupdesign.util.ThemeHelper
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.ui.ThorTheme

/**
 * The setup wizard's device step (org.lineageos.settings.device.SUW_SETTINGS): calibrates the
 * sticks and triggers when no calibration of this controller is saved yet, and finishes at once
 * otherwise. It is a page of the wizard itself (GlifLayout header, card, footer buttons); the
 * calibration is the one of [CalibrationActivity].
 */
class SetupCalibrationActivity : AppCompatActivity() {
    private val viewModel: CalibrationViewModel by viewModels()

    private lateinit var layout: GlifLayout
    private lateinit var visuals: ComposeView
    private lateinit var primaryButton: FooterButton
    private lateinit var secondaryButton: FooterButton

    /** null while the controller is starting, then whether it answered. */
    private var controllerReady: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.applyTheme(this)
        ThemeHelper.trySetDynamicColor(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.setup_calibration)
        TransitionHelper.applyForwardTransition(this, TRANSITION, true)

        layout = findViewById(R.id.setup_wizard_layout)
        // Hidden until it is known that the step is needed, so a calibrated device never sees it.
        layout.visibility = View.INVISIBLE

        val footer = layout.getMixin(FooterBarMixin::class.java)
        primaryButton =
            FooterButton.Builder(this)
                .setText(R.string.calibration_start)
                .setListener { onPrimary() }
                .setButtonType(FooterButton.ButtonType.NEXT)
                .build()
        secondaryButton =
            FooterButton.Builder(this)
                .setText(R.string.setup_calibration_skip)
                .setListener { onSecondary() }
                .setButtonType(FooterButton.ButtonType.SKIP)
                .build()
        footer.setPrimaryButton(primaryButton)
        footer.setSecondaryButton(secondaryButton)

        visuals = findViewById(R.id.calibration_visuals)
        visuals.setContent {
            ThorTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (state.phase) {
                        CalibrationPhase.Intro -> {}
                        CalibrationPhase.Test -> CalibrationTestVisuals(state = state)
                        else -> CalibrationPhaseVisuals(state.phase, state.currentSample)
                    }
                }
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (viewModel.uiState.value.phase == CalibrationPhase.Intro) {
                        // Back to the wizard's previous page.
                        setResult(RESULT_CANCELED)
                        finish()
                        TransitionHelper.applyBackwardTransition(
                            this@SetupCalibrationActivity, TRANSITION, true)
                    } else {
                        viewModel.retryCalibration()
                    }
                }
            },
        )

        lifecycleScope.launch {
            if (SetupCalibration.isCalibrated()) {
                finishStep(RESULT_OK)
                return@launch
            }
            layout.visibility = View.VISIBLE
            render(viewModel.uiState.value)
            controllerReady = SetupCalibration.awaitController()
            render(viewModel.uiState.value)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.uiState.collect(::render) }
        }
    }

    private fun render(state: CalibrationUiState) {
        val phase = state.phase
        when (phase) {
            CalibrationPhase.Intro -> {
                layout.setHeaderText(R.string.setup_calibration_title)
                layout.setDescriptionText(
                    getText(
                        when (controllerReady) {
                            null -> R.string.setup_calibration_waiting
                            true -> R.string.setup_calibration_description
                            false -> R.string.setup_calibration_unavailable
                        }
                    )
                )
                if (controllerReady == false) {
                    primaryButton.setText(this, R.string.setup_calibration_continue)
                    primaryButton.isEnabled = true
                    secondaryButton.visibility = View.GONE
                } else {
                    primaryButton.setText(this, R.string.calibration_start)
                    primaryButton.isEnabled = controllerReady == true
                    secondaryButton.setText(this, R.string.setup_calibration_skip)
                    secondaryButton.visibility = View.VISIBLE
                }
                visuals.visibility = View.GONE
            }

            CalibrationPhase.Test -> {
                layout.setHeaderText(phase.titleRes)
                layout.setDescriptionText(getText(phase.descriptionRes))
                primaryButton.setText(this, R.string.calibration_accept)
                primaryButton.isEnabled = !state.saving
                secondaryButton.setText(this, R.string.calibration_retry)
                secondaryButton.isEnabled = !state.saving
                secondaryButton.visibility = View.VISIBLE
                visuals.visibility = View.VISIBLE
            }

            else -> {
                layout.setHeaderText(phase.titleRes)
                layout.setDescriptionText(getText(phase.descriptionRes))
                primaryButton.setText(this, R.string.calibration_next)
                val wasEnabled = primaryButton.isEnabled
                primaryButton.isEnabled = state.readyToAdvance
                // The sticks are busy during a step: put focus on Next once it can be pressed,
                // so the A button advances.
                if (state.readyToAdvance && !wasEnabled) {
                    layout.getMixin(FooterBarMixin::class.java).primaryButtonView?.requestFocus()
                }
                secondaryButton.visibility = View.GONE
                visuals.visibility = View.VISIBLE
            }
        }
    }

    private fun onPrimary() {
        when (viewModel.uiState.value.phase) {
            CalibrationPhase.Intro ->
                if (controllerReady == false) {
                    finishStep(ResultCodes.RESULT_SKIP)
                } else {
                    viewModel.startCalibration()
                }

            CalibrationPhase.Test ->
                viewModel.acceptCalibration { ok ->
                    if (ok) {
                        finishStep(RESULT_OK)
                    } else {
                        Toast.makeText(this, R.string.error_apply, Toast.LENGTH_SHORT).show()
                        viewModel.retryCalibration()
                    }
                }

            else -> viewModel.advancePhase()
        }
    }

    private fun onSecondary() {
        when (viewModel.uiState.value.phase) {
            CalibrationPhase.Intro -> finishStep(ResultCodes.RESULT_SKIP)
            CalibrationPhase.Test -> viewModel.retryCalibration()
            else -> {}
        }
    }

    /** Hands the wizard over to its next page. */
    private fun finishStep(resultCode: Int) {
        setResult(resultCode)
        finish()
    }

    private companion object {
        const val TRANSITION = TransitionHelper.TRANSITION_FADE_THROUGH
    }
}
