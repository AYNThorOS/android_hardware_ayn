/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.input

import android.content.Context
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.hal.Handheld
import vendor.ayn.hardware.handheld.GyroConfig
import vendor.ayn.hardware.handheld.MouseConfig

/**
 * Gyro aiming and mouse mode: the settings in [ThorSettings] are the source of truth, and this
 * pushes them to the HAL, which keeps nothing across a restart. KeyHandler's InputModeSwitcher
 * calls it (through [InputModeReceiver]) at boot and whenever a setting changes.
 */
object InputModes {
    private const val TAG = "ThorInputModes"

    /** IGamepad ignore mask bits of the [ThorSettings.GYRO_BUTTON_L1]..R3 buttons. */
    private val GYRO_BUTTON_BITS = intArrayOf(8, 9, 16, 17, 12, 13)
    private const val LEFT_STICK = 18
    private const val RIGHT_STICK = 19

    private val mutex = Mutex()

    /** The gyro settings as the HAL takes them. */
    fun gyroConfig(context: Context): GyroConfig {
        val cr = context.contentResolver
        fun sensitivity(value: Int) = value.coerceIn(1, 10)
        val x =
            sensitivity(
                ThorSettings.getInt(
                    cr,
                    ThorSettings.GYRO_SENSITIVITY,
                    ThorSettings.GYRO_SENSITIVITY_DEFAULT,
                )
            )
        val y =
            ThorSettings.getInt(
                    cr,
                    ThorSettings.GYRO_SENSITIVITY_Y,
                    ThorSettings.GYRO_SENSITIVITY_LINKED,
                )
                .let { if (it == ThorSettings.GYRO_SENSITIVITY_LINKED) x else sensitivity(it) }
        val button =
            GYRO_BUTTON_BITS.getOrElse(
                ThorSettings.getInt(cr, ThorSettings.GYRO_BUTTON, ThorSettings.GYRO_BUTTON_L2)
            ) {
                GYRO_BUTTON_BITS[ThorSettings.GYRO_BUTTON_L2]
            }
        return GyroConfig().apply {
            mode =
                ThorSettings.getInt(cr, ThorSettings.GYRO_MODE, ThorSettings.GYRO_OFF)
                    .takeIf { it in GyroConfig.MODE_OFF..GyroConfig.MODE_ALWAYS }
                    ?: GyroConfig.MODE_OFF
            this.button = button
            stick =
                if (
                    ThorSettings.getInt(
                        cr,
                        ThorSettings.GYRO_TARGET,
                        ThorSettings.GYRO_TARGET_RIGHT,
                    ) == ThorSettings.GYRO_TARGET_LEFT
                ) {
                    LEFT_STICK
                } else {
                    RIGHT_STICK
                }
            sensitivityX = x
            sensitivityY = y
            invertY = ThorSettings.getInt(cr, ThorSettings.GYRO_INVERT_Y, 0) != 0
            deadzone =
                ThorSettings.getInt(
                        cr,
                        ThorSettings.GYRO_DEADZONE,
                        ThorSettings.GYRO_DEADZONE_SMALL,
                    )
                    .coerceIn(GyroConfig.DEADZONE_SMALL, GyroConfig.DEADZONE_LARGE)
        }
    }

    /** The mouse settings as the HAL takes them. */
    fun mouseConfig(context: Context): MouseConfig {
        val cr = context.contentResolver
        return MouseConfig().apply {
            enabled = ThorSettings.getInt(cr, ThorSettings.MOUSE_MODE, 0) != 0
            pointerSpeed =
                ThorSettings.getInt(cr, ThorSettings.MOUSE_SPEED, ThorSettings.MOUSE_SPEED_DEFAULT)
                    .coerceIn(1, 10)
            scrollSpeed =
                ThorSettings.getInt(
                        cr,
                        ThorSettings.MOUSE_SCROLL_SPEED,
                        ThorSettings.MOUSE_SPEED_DEFAULT,
                    )
                    .coerceIn(1, 10)
        }
    }

    /**
     * Pushes the settings to the HAL. With [announce], a toast says when mouse mode turned on or
     * off. If mouse mode can't start, its setting goes back to off.
     */
    suspend fun apply(context: Context, announce: Boolean) {
        val app = context.applicationContext
        mutex.withLock {
            val gyro = gyroConfig(app)
            val mouse = mouseConfig(app)
            val wasOn = Handheld.gamepad.call { it.mouseConfig.enabled }.getOrNull()
            val mouseResult = Handheld.gamepad.call { it.setMouseConfig(mouse) }
            Handheld.gamepad.call { it.setGyroConfig(gyro) }
                .onFailure { Log.w(TAG, "Gyro aiming not applied", it) }
            if (mouseResult.isFailure) {
                Log.w(TAG, "Mouse mode not applied", mouseResult.exceptionOrNull())
                if (mouse.enabled) {
                    ThorSettings.putInt(app.contentResolver, ThorSettings.MOUSE_MODE, 0)
                }
            }
            val isOn = Handheld.gamepad.call { it.mouseConfig.enabled }.getOrNull()
            if (announce && isOn != null && wasOn != null && isOn != wasOn) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                            app,
                            if (isOn) R.string.mouse_mode_on else R.string.mouse_mode_off,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            }
        }
    }
}
