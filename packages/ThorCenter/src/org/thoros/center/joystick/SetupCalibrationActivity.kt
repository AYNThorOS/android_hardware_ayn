/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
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
import com.google.android.setupdesign.template.IconMixin
import com.google.android.setupdesign.transition.TransitionHelper
import kotlinx.coroutines.launch
import org.thoros.center.R
import org.thoros.center.ui.ThorSetupTheme

/**
 * The setup wizard's device step (org.lineageos.settings.device.SUW_SETTINGS): calibrates the
 * sticks and triggers when no calibration of this controller is saved yet, and otherwise offers
 * to keep the saved one (from an earlier install: it lives on the persist partition) or to
 * calibrate again. It is a page of the wizard itself (GlifLayout header, card, footer buttons);
 * the calibration is the one of [CalibrationActivity].
 */
class SetupCalibrationActivity : AppCompatActivity() {
    private val viewModel: CalibrationViewModel by viewModels()

    private lateinit var layout: GlifLayout
    private lateinit var visuals: ComposeView
    private lateinit var primaryButton: FooterButton
    private lateinit var secondaryButton: FooterButton

    /** null while the controller is starting, then whether it answered. */
    private var controllerReady: Boolean? = null

    /** Whether a calibration of this controller was saved before this step. */
    private var calibrated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // The manifest theme (Theme.ThorCenter.Setup), as Lineage's pages use theirs:
        // ThemeHelper.applyTheme would replace it and drop sudUsePartnerHeavyTheme, and with it
        // the wizard's partner styling of the header, colours and buttons.
        super.onCreate(savedInstanceState)
        setContentView(R.layout.setup_calibration)
        TransitionHelper.applyForwardTransition(this, TRANSITION, true)

        layout = findViewById(R.id.setup_wizard_layout)
        setHeaderIcon()
        // Hidden until it is known whether a calibration is saved, so the page doesn't change its
        // text as it appears.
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
            ThorSetupTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (state.phase) {
                        CalibrationPhase.Intro -> {}
                        CalibrationPhase.Test -> CalibrationTestVisuals(state = state)
                        else ->
                            CalibrationPhaseVisuals(
                                state.phase, state.currentSample, state.releases)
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
            calibrated = SetupCalibration.isCalibrated()
            layout.visibility = View.VISIBLE
            render(viewModel.uiState.value)
            controllerReady = SetupCalibration.awaitController()
            render(viewModel.uiState.value)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.uiState.collect(::render) }
        }
    }

    // The sticks, triggers and buttons being calibrated must not act on the page.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        CalibrationInput.dropsKey(event, viewModel.uiState.value.phase) ||
            super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        CalibrationInput.dropsMotion(event, viewModel.uiState.value.phase) ||
            super.dispatchGenericMotionEvent(event)

    /** The header icon as Lineage's wizard pages set it (GlifTemplate.setIcon). */
    private fun setHeaderIcon() {
        val icon = getDrawable(R.drawable.ic_nav_controls)?.mutate() ?: return
        obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent)).use {
            icon.setTintList(it.getColorStateList(0))
        }
        layout.setIcon(icon)
        layout.getMixin(IconMixin::class.java)?.setUpscaleIcon(true)
    }

    private fun render(state: CalibrationUiState) {
        val phase = state.phase
        if (phase == CalibrationPhase.Intro && calibrated) {
            renderSaved()
            return
        }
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
                    secondaryButton.isEnabled = true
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

    /** A calibration is saved: Next keeps it, calibrating again needs the controller. */
    private fun renderSaved() {
        layout.setHeaderText(R.string.setup_calibration_saved_title)
        layout.setDescriptionText(getText(R.string.setup_calibration_saved_description))
        primaryButton.setText(this, R.string.setup_calibration_continue)
        primaryButton.isEnabled = true
        secondaryButton.setText(this, R.string.setup_calibration_again)
        secondaryButton.isEnabled = controllerReady == true
        secondaryButton.visibility = if (controllerReady == false) View.GONE else View.VISIBLE
        visuals.visibility = View.GONE
    }

    private fun onPrimary() {
        when (viewModel.uiState.value.phase) {
            CalibrationPhase.Intro ->
                if (calibrated) {
                    finishStep(RESULT_OK)
                } else if (controllerReady == false) {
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
            CalibrationPhase.Intro ->
                if (calibrated) viewModel.startCalibration()
                else finishStep(ResultCodes.RESULT_SKIP)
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
