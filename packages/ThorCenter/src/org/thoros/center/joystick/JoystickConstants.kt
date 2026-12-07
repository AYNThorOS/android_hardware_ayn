/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

object JoystickConstants {
    // Raw axes (IGamepad.getRawAxes): keys, lx, ly, rx, ry, hat2y, hat2x
    // Sticks are signed ints around 0; hat2y/hat2x are the triggers.

    const val POLL_INTERVAL_MS = 16L // ~60 Hz

    // Kernel default for display normalization
    const val DEFAULT_STICK_MAX = 1350

    // How long each step waits before even checking readiness
    const val PHASE_CENTER_MIN_DURATION_MS = 2000L
    const val PHASE_RANGE_MIN_DURATION_MS = 3000L
    const val PHASE_DEADZONE_MIN_DURATION_MS = 2000L

    const val CENTER_MAX_VARIANCE = 100
    const val RANGE_MIN_DIRECTIONAL = 600 // per direction from center

    const val DEADZONE_NOISE_MULTIPLIER = 1.5f
    const val MIN_DEADZONE = 3
    const val MAX_DEADZONE = 200

    // Calibration format (20 fields):
    // Per stick axis: min:max:center:deadzone (x4)
    // Then hats: min:max:min:max
}
