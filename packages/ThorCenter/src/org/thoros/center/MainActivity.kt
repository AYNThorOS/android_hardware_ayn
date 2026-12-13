/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.thoros.center.ui.Destination
import org.thoros.center.ui.Destinations
import org.thoros.center.ui.Tab
import org.thoros.center.ui.ThorCenterApp
import org.thoros.center.ui.ThorNavigation
import org.thoros.center.ui.ThorTheme
import org.thoros.center.ui.components.HintHost
import org.thoros.center.ui.components.PadInput
import org.thoros.center.ui.components.SystemBars
import org.thoros.center.ui.panes.GamesSelection

class MainActivity : ComponentActivity() {
    private val navigation = ThorNavigation()
    private val hints = HintHost()
    private val pad = PadInput { button, repeat -> hints.dispatch(button, repeat) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val saved = Tab.fromKey(savedInstanceState?.getString(STATE_TAB))
        if (saved != null) {
            navigation.tab = saved
        } else {
            navigation.open(destinationFrom(intent) ?: Destination(Tab.HOME))
        }
        if (savedInstanceState == null) openGame(intent)
        setContent { ThorTheme { ThorCenterApp(navigation = navigation, hints = hints) } }
        SystemBars.hideNavigation(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The hint bar stands in for the navigation bar; hide it again after a dialog or a swipe.
        if (hasFocus) SystemBars.hideNavigation(window)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        destinationFrom(intent)?.let(navigation::open)
        openGame(intent)
    }

    /** L1, R1, L2, R2, X and Y go to the hints of the screen on display. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        pad.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        pad.onMotion(event)
        return super.dispatchGenericMotionEvent(event)
    }

    /** Opens the page of the game [EXTRA_GAME], if set. */
    private fun openGame(intent: Intent?) {
        val game = intent?.getStringExtra(EXTRA_GAME) ?: return
        navigation.open(Destination(Tab.GAMES))
        GamesSelection.editing = game
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, navigation.tab.key)
    }

    /** The tab and section asked for by a Settings search result or by [EXTRA_PANE]. */
    private fun destinationFrom(intent: Intent?): Destination? =
        Destinations.fromKey(intent?.getStringExtra(EXTRA_FRAGMENT_ARG_KEY))
            ?: Destinations.fromKey(intent?.getStringExtra(EXTRA_PANE))

    companion object {
        /**
         * Optional pane key for org.thoros.center.action.OPEN: "overview", "games",
         * "performance", "cooling", "displays", "controls", "lighting", "battery", "advanced"
         * (each opens the tab and section that hold it), or a tab key.
         */
        const val EXTRA_PANE = "org.thoros.center.extra.PANE"

        /** Optional package: opens its page in the Games tab. */
        const val EXTRA_GAME = "org.thoros.center.extra.GAME"

        /** Set by Settings search to the key of the result. */
        private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
        private const val STATE_TAB = "tab"
    }
}
