/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.thoros.center.ui.Pane
import org.thoros.center.ui.panes.GamesSelection
import org.thoros.center.ui.ThorCenterApp
import org.thoros.center.ui.ThorTheme

class MainActivity : ComponentActivity() {
    private var pane by mutableStateOf(Pane.OVERVIEW)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pane =
            savedInstanceState?.getString(STATE_PANE)?.let(Pane::fromKey)
                ?: paneFrom(intent)
                ?: Pane.OVERVIEW
        if (savedInstanceState == null) openGame(intent)
        setContent { ThorTheme { ThorCenterApp(pane = pane, onPaneSelected = { pane = it }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        paneFrom(intent)?.let { pane = it }
        openGame(intent)
    }

    /** Opens the game profile editor for [EXTRA_GAME], if set. */
    private fun openGame(intent: Intent?) {
        val game = intent?.getStringExtra(EXTRA_GAME) ?: return
        pane = Pane.GAMES
        GamesSelection.editing = game
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PANE, pane.key)
    }

    /** The pane asked for by a Settings search result or by [EXTRA_PANE]. */
    private fun paneFrom(intent: Intent?): Pane? =
        Pane.fromKey(intent?.getStringExtra(EXTRA_FRAGMENT_ARG_KEY))
            ?: Pane.fromKey(intent?.getStringExtra(EXTRA_PANE))

    companion object {
        /** Optional pane key ("cooling", "displays"...) for org.thoros.center.action.OPEN. */
        const val EXTRA_PANE = "org.thoros.center.extra.PANE"

        /** Optional package: opens its game profile in the Games pane. */
        const val EXTRA_GAME = "org.thoros.center.extra.GAME"

        /** Set by Settings search to the key of the result. */
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val STATE_PANE = "pane"
    }
}
