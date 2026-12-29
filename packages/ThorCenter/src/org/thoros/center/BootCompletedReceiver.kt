/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.joystick.SetupCalibration
import org.thoros.center.profiles.GameProfileApplier
import org.thoros.center.profiles.GameProfileReceiver

/**
 * Restores what the framework doesn't keep across reboots: the built-in controller's display
 * association. Everything else (fan, lights, profile, calibration, caps) is persisted by the HAL.
 * Also reminds the user to calibrate the controls if that was skipped in the setup wizard.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        ControllerFocus.restore(context)
        // Restarted while playing: the HAL kept that game's gamepad layout.
        if (GameProfileApplier.hasGameLayout(context)) GameProfileReceiver.reapply(context, null)

        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                SetupCalibration.remindIfNeeded(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
