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
    const val PHASE_TRIGGER_REST_MIN_DURATION_MS = 2000L
    const val PHASE_TRIGGER_PRESS_MIN_DURATION_MS = 2000L

    const val CENTER_MAX_VARIANCE = 100
    const val RANGE_MIN_DIRECTIONAL = 600 // per direction from center

    const val DEADZONE_NOISE_MULTIPLIER = 1.5f
    const val MIN_DEADZONE = 3
    const val MAX_DEADZONE = 200

    // Triggers, in raw units. The driver maps the calibration max to released and the min to
    // fully pressed (moorechip_map_trigger_val); the min may be above the max.
    // Kernel default range, for display normalization
    const val DEFAULT_TRIGGER_MAX = 1900
    const val TRIGGER_MIN_TRAVEL = 300 // from released to the deepest press
    // Each end is pulled in by this share of the travel, so a released trigger reads 0 and a
    // full press reaches the top even when the trigger doesn't travel quite as far every time.
    // The rest position drifts by several percent over time, so the rest end gets more room.
    const val TRIGGER_REST_MARGIN = 0.10f
    const val TRIGGER_FULL_MARGIN = 0.03f

    // Calibration format (20 fields):
    // Per stick axis: min:max:center:deadzone (x4)
    // Then hats: min:max:min:max
}
