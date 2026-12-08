/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import org.thoros.center.hal.Handheld

class JoystickSampler {
    // Reads go through the gamepad HAL (never sysfs); Handheld runs them off the main thread.
    fun samples(): Flow<JoystickSample> = flow {
        while (currentCoroutineContext().isActive) {
            val sample = poll()
            if (sample != null) {
                emit(sample)
            }
            delay(JoystickConstants.POLL_INTERVAL_MS)
        }
    }

    private suspend fun poll(): JoystickSample? =
        Handheld.gamepad.call { it.getRawAxes() }.getOrNull()?.let(JoystickSample::fromRawAxes)

    /** Restarts the MCU's own min/max tracking, which runs at the full sensor rate. */
    suspend fun resetRange(): Boolean = Handheld.gamepad.call { it.resetRawRange() }.isSuccess

    /** The extremes since [resetRange], in the order of IGamepad.getRawRange. */
    suspend fun range(): IntArray? =
        Handheld.gamepad.call { it.getRawRange() }.getOrNull()?.takeIf { it.size == 12 }
}
