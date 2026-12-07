/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.ayn.joystick

import android.content.Context
import androidx.preference.PreferenceManager
import org.lineageos.settings.ayn.utils.NodeUtils

object CalibrationPersistence {
    /**
     * Writes the stick calibration to the kernel. The wizard doesn't calibrate triggers, so keep
     * whatever the kernel currently uses for them (driver defaults or device tree values).
     */
    private fun writeToKernel(data: CalibrationData): String? {
        val triggers =
            NodeUtils.read(JoystickConstants.SYSFS_CALIBRATION_PATH)?.let {
                TriggerCalibration.fromSysfsString(it)
            } ?: return null
        val str = data.toSysfsString(triggers)
        return str.takeIf { NodeUtils.write(JoystickConstants.SYSFS_CALIBRATION_PATH, it) }
    }

    fun save(context: Context, data: CalibrationData): Boolean {
        val str = writeToKernel(data) ?: return false
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().putString(JoystickConstants.PREF_KEY_CALIBRATION, str).apply()
        return true
    }

    fun load(context: Context): CalibrationData? {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val str = prefs.getString(JoystickConstants.PREF_KEY_CALIBRATION, null) ?: return null
        return CalibrationData.fromSysfsString(str)
    }

    fun restoreOnBoot(context: Context) {
        load(context)?.let { writeToKernel(it) }
    }
}
