/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.ui.components.Choice

/** The ways Home leaves a game, with their names and what they do. */
private val HOME_MODES =
    listOf(
        Triple(
            ThorSettings.HOME_SINGLE,
            R.string.home_in_games_single,
            R.string.home_in_games_single_summary,
        ),
        Triple(
            ThorSettings.HOME_DOUBLE,
            R.string.home_in_games_double,
            R.string.home_in_games_double_summary,
        ),
        Triple(ThorSettings.HOME_HOLD, R.string.home_in_games_hold, R.string.home_in_games_hold_summary),
    )

@Composable
private fun homeInGames(): Int {
    val cr = LocalContext.current.contentResolver
    val mode by
        remember {
                ThorSettings.intFlow(cr, ThorSettings.HOME_IN_GAMES, ThorSettings.HOME_IN_GAMES_DEFAULT)
            }
            .collectAsStateWithLifecycle(ThorSettings.HOME_IN_GAMES_DEFAULT)
    return mode
}

/** The Buttons row's summary: what Home does in games now. */
@Composable
internal fun homeInGamesSummary(): String {
    val mode = homeInGames()
    val summary =
        HOME_MODES.firstOrNull { it.first == mode }?.third ?: R.string.home_in_games_double_summary
    return stringResource(summary)
}

/**
 * Controls > Buttons > Home in games: how Home on the controller leaves a game of Games that is
 * on the top screen. Applied by HomeGuard in system_server.
 */
@Composable
internal fun HomeInGamesPage(onBack: () -> Unit) {
    val cr = LocalContext.current.contentResolver
    ChoicePage(
        title = stringResource(R.string.home_in_games_title),
        options = HOME_MODES.map { (mode, label, _) -> Choice(mode, stringResource(label)) },
        selected = homeInGames(),
        onSelect = { ThorSettings.putInt(cr, ThorSettings.HOME_IN_GAMES, it) },
        onBack = onBack,
    )
}
