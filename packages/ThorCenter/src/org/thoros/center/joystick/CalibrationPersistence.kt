/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import org.thoros.center.hal.Handheld

/** The gamepad HAL applies the calibration, stores it and restores it at every boot. */
object CalibrationPersistence {
    /**
     * Writes the stick and trigger calibration in one go, in the driver's 20-field format. This is
     * the only place the wizard's result reaches the HAL.
     */
    suspend fun save(sticks: CalibrationData, triggers: TriggerCalibration): Boolean =
        Handheld.gamepad.call { it.setCalibration(sticks.toSysfsString(triggers)) }.isSuccess
}
