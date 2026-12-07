/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import org.thoros.center.hal.Handheld

/** The gamepad HAL applies the calibration and restores it at every boot. */
object CalibrationPersistence {
    /**
     * Writes the stick calibration. The wizard doesn't calibrate triggers, so keep whatever the
     * kernel currently uses for them (driver defaults or device tree values).
     */
    suspend fun save(data: CalibrationData): Boolean =
        Handheld.gamepad
            .call { gamepad ->
                val triggers =
                    TriggerCalibration.fromSysfsString(gamepad.getCalibration().orEmpty())
                        ?: throw IllegalArgumentException("Unreadable calibration")
                gamepad.setCalibration(data.toSysfsString(triggers))
            }
            .isSuccess
}
