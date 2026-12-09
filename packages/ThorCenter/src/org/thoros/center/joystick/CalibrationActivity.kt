/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import kotlin.math.abs
import org.thoros.center.ui.ThorTheme

class CalibrationActivity : ComponentActivity() {
    private val viewModel: CalibrationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            ThorTheme {
                Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    CalibrationScreen(viewModel = viewModel, onFinish = { finish() })
                }
            }
        }
    }

    // The sticks, triggers and buttons being calibrated must not act on the page.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        CalibrationInput.dropsKey(event, viewModel.uiState.value.phase) ||
            super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        CalibrationInput.dropsMotion(event, viewModel.uiState.value.phase) ||
            super.dispatchGenericMotionEvent(event)
}

/**
 * Keeps the controls being calibrated from acting on the page. The calibration reads them from
 * the gamepad HAL, not from input events, but the same movements also reach the window: a stick
 * moves focus like the D-pad (ViewRootImpl turns it into D-pad keys), and the triggers and face
 * buttons can press whatever has focus. So while calibrating, the activities drop:
 * - stick movement, so focus stays put (the D-pad still moves it while the sticks are centred);
 * - every gamepad button but A, which presses the focused button: Next, once it appears;
 * - B (it falls back to Back) during the measuring steps, where Back would start over.
 *
 * Touch and the Thor's own Back, Home and AYN buttons still work, so there is always a way out.
 * Nothing is changed in the driver: its input mask is saved across reboots, and an app that died
 * in a calibration would leave the controls off.
 */
object CalibrationInput {
    /** ViewRootImpl moves focus from 0.5 of a stick's travel: drop well before that. */
    private const val STICK_DROP = 0.35f

    private val STICK_AXES =
        intArrayOf(
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_RX,
            MotionEvent.AXIS_RY,
        )

    /** Gamepad keys that still work while calibrating: press, D-pad and the Thor's Back key. */
    private val ALLOWED_KEYS =
        setOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BACK,
        )

    private fun calibrating(phase: CalibrationPhase) = phase != CalibrationPhase.Intro

    private fun fromController(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    /** True if [event] must not reach the page in [phase]. */
    fun dropsKey(event: KeyEvent, phase: CalibrationPhase): Boolean {
        if (!calibrating(phase) || !fromController(event.source)) return false
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B) return phase != CalibrationPhase.Test
        return event.keyCode !in ALLOWED_KEYS
    }

    /** True if [event] must not reach the page in [phase]: a stick away from the centre. */
    fun dropsMotion(event: MotionEvent, phase: CalibrationPhase): Boolean {
        if (!calibrating(phase) || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
        return STICK_AXES.any { abs(event.getAxisValue(it)) >= STICK_DROP }
    }
}
