/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import org.thoros.center.hal.Handheld

/** The gamepad HAL applies the calibration, stores it and restores it at every boot. */
object CalibrationPersistence {
    /** Applies and saves the whole calibration. False if the driver rejected it. */
    suspend fun save(calibration: Calibration): Boolean =
        Handheld.gamepad.call { it.setCalibration(calibration.toValues()) }.isSuccess
}
