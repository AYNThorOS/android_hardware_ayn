/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.thoros.center.hal.Handheld
import org.thoros.center.ui.Labels
import org.thoros.center.vm.ProfileCoupling

/** AYN button actions that need the HAL, sent by KeyHandler: e.g. the next performance profile. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CYCLE_PROFILE) return
        val step = intent.getIntExtra(EXTRA_STEP, 1)
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val current = Handheld.performance.call { it.getProfile() }.getOrNull()
                    ?: return@launch
                val profiles = Labels.PROFILES
                val index = profiles.indexOf(current).coerceAtLeast(0)
                val next = profiles[(index + step).mod(profiles.size)]
                if (ProfileCoupling.apply(next)) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                                app,
                                app.getString(
                                    R.string.toast_profile,
                                    app.getString(Labels.profile(next)),
                                ),
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_CYCLE_PROFILE = "org.thoros.center.action.CYCLE_PROFILE"
        const val EXTRA_STEP = "org.thoros.center.extra.STEP"
    }
}
