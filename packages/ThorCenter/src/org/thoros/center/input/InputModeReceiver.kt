/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.input

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Pushes the gyro aiming and mouse mode settings to the HAL, as KeyHandler's InputModeSwitcher
 * asks at boot and whenever one of them changes.
 */
class InputModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_APPLY) return
        val announce = intent.getBooleanExtra(EXTRA_ANNOUNCE, false)
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                InputModes.apply(app, announce)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_APPLY = "org.thoros.center.action.APPLY_INPUT_MODES"
        const val EXTRA_ANNOUNCE = "org.thoros.center.extra.ANNOUNCE"
    }
}
