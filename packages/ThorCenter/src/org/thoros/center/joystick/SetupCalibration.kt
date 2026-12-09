/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.thoros.center.R
import org.thoros.center.hal.Handheld

/**
 * Whether the controls still need a calibration, for the setup wizard step and the reminder after
 * setup. The gamepad HAL keeps the calibration on the persist partition with the uid of the
 * controller it was measured on, so this survives factory resets and clean installs.
 */
object SetupCalibration {
    private const val CHANNEL_ID = "calibration"
    private const val NOTIFICATION_ID = 1

    /** The controller's driver flashes its firmware at the first boot, in a few seconds. */
    private const val CONTROLLER_TIMEOUT_MS = 30_000L
    private const val CONTROLLER_POLL_MS = 250L

    /** True if a calibration of this controller is saved, or if there is no gamepad HAL. */
    suspend fun isCalibrated(): Boolean =
        !Handheld.gamepad.isDeclared() ||
            Handheld.gamepad.call { it.isCalibrated() }.getOrDefault(false)

    /** Waits until the controller runs and can be sampled. False if it didn't start. */
    suspend fun awaitController(): Boolean =
        withTimeoutOrNull(CONTROLLER_TIMEOUT_MS) {
            while (!isControllerRunning()) delay(CONTROLLER_POLL_MS)
            true
        } ?: false

    private suspend fun isControllerRunning(): Boolean =
        Handheld.gamepad
            .call { it.getFirmwareInfo() }
            .getOrNull()
            ?.lineSequence()
            ?.any { it.trim() == "state: running" } == true

    /**
     * After setup, reminds the user of a calibration they skipped (or that a replaced controller
     * needs). The setup wizard's own step covers devices still in setup.
     */
    suspend fun remindIfNeeded(context: Context) {
        val setupComplete =
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0)
        if (setupComplete == 0 || isCalibrated()) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.calibration_notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, CalibrationActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
        manager.notify(
            NOTIFICATION_ID,
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nav_controls)
                .setContentTitle(context.getString(R.string.calibration_notification_title))
                .setContentText(context.getString(R.string.calibration_notification_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Removes the reminder once the controls are calibrated. */
    fun cancelReminder(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }
}
