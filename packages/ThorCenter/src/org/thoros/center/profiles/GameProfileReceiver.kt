/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.profiles

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Applies the profile of the game in front, as KeyHandler's GameProfileSwitcher reports it (no
 * package: no game with a profile is in front). Thor Center sends it too, to apply an edited
 * profile again.
 */
class GameProfileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_APPLY) return
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        val rotated = intent.getBooleanExtra(EXTRA_ROTATED, false)
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                // One at a time, in order.
                mutex.withLock {
                    if (rotated) {
                        GameProfileApplier.reapplyMapping(app, pkg)
                    } else {
                        GameProfileApplier.apply(app, pkg)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_APPLY = "org.thoros.center.action.APPLY_GAME_PROFILE"
        const val EXTRA_PACKAGE = "org.thoros.center.extra.PACKAGE"
        const val EXTRA_ROTATED = "org.thoros.center.extra.ROTATED"

        private val mutex = Mutex()

        /** Applies [pkg]'s profile now, e.g. after the mapper editor turned its mapping off. */
        fun reapply(context: Context, pkg: String?) {
            context.sendBroadcast(
                Intent(ACTION_APPLY)
                    .setClass(context, GameProfileReceiver::class.java)
                    .apply { pkg?.let { putExtra(EXTRA_PACKAGE, it) } }
            )
        }
    }
}
