/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.thoros.center.displays.ControllerFocus

/**
 * Restores what the framework doesn't keep across reboots: the built-in controller's display
 * association. Everything else (fan, lights, profile, calibration, caps) is persisted by the HAL.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        ControllerFocus.restore(context)
    }
}
