/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.thoros.center.R
import org.thoros.center.ThorSettings
import org.thoros.center.displays.ControllerFocus
import org.thoros.center.mapper.MapperActivity
import org.thoros.center.mirror.MirrorActivity
import org.thoros.center.profiles.GameProfile
import org.thoros.center.profiles.GameProfileApplier
import org.thoros.center.profiles.GameProfiles
import org.thoros.center.ui.Labels
import org.thoros.center.ui.TabHints
import org.thoros.center.ui.components.ButtonKind
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.DialogText
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.Hint
import org.thoros.center.ui.components.LabeledGroup
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.PadButton
import org.thoros.center.ui.components.PaneScaffold
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RestoreFocus
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionState
import org.thoros.center.ui.components.SubPage
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorDialog
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.opener
import org.thoros.center.ui.components.rememberOpener
import org.thoros.center.vm.ControlsViewModel

/** The game whose page is open in the Games tab, if any. Set by MainActivity too. */
object GamesSelection {
    var editing by mutableStateOf<String?>(null)
}

/** Games: the list of games, and each game's page with what changes while it's in front. */
@Composable
fun GamesTab(sections: SectionState) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val profiles by
        remember { GameProfiles.flow(cr) }.collectAsStateWithLifecycle(GameProfiles.load(cr))
    val editing = GamesSelection.editing
    val opener = rememberOpener()

    if (editing != null) {
        GamePage(
            pkg = editing,
            profile = profiles[editing] ?: GameProfile(),
            games = profiles.keys.toList(),
        )
    } else {
        TabHints(sections, sectioned = false)
        RestoreFocus(opener)
        GameList(profiles, sections, onOpen = { pkg ->
            opener.opened(pkg)
            GamesSelection.editing = pkg
        }, rowModifier = { Modifier.opener(opener, it) })
    }
}

/** How many settings, tools included, a game changes. */
private fun changedCount(p: GameProfile): Int =
    listOfNotNull(
            p.performance,
            p.fan,
            p.controller,
            p.layout,
            p.screens,
            p.blankBottom?.takeIf { it },
            p.forceLandscape,
            p.stickLights,
            p.statsOverlay,
            p.bypass,
            p.gyro,
            p.mirror,
        )
        .size + (if (p.mapping.isNotEmpty()) 1 else 0)

@Composable
private fun GameList(
    profiles: Map<String, GameProfile>,
    sections: SectionState,
    onOpen: (String) -> Unit,
    rowModifier: (String) -> Modifier,
) {
    val context = LocalContext.current
    val cr = context.contentResolver
    var picking by remember { mutableStateOf(false) }
    val iconPx = (40 * context.resources.displayMetrics.density).toInt()
    val entries by
        produceState<List<AppEntry?>>(emptyList(), profiles.keys) {
            value =
                withContext(Dispatchers.IO) {
                    profiles.keys.map { Apps.entry(context, it, iconPx) }
                }
        }
    val active = remember(profiles) { GameProfileApplier.activeGame(context) }

    PaneScaffold(sections.scroll) {
        PillButton(
            text = stringResource(R.string.games_add),
            onClick = { picking = true },
            kind = ButtonKind.Primary,
        )
        if (profiles.isEmpty()) {
            ThorCard { FooterText(stringResource(R.string.games_empty)) }
        } else {
            RowGroup {
                val keys = profiles.keys.toList()
                keys.forEachIndexed { i, pkg ->
                    val entry = entries.getOrNull(i)
                    val installed = entries.isEmpty() || entry != null
                    val changed = changedCount(profiles.getValue(pkg))
                    LinkRow(
                        title = entry?.label ?: pkg,
                        summary =
                            when {
                                !installed -> stringResource(R.string.games_not_installed)
                                changed == 0 -> stringResource(R.string.games_changes_nothing)
                                else -> pluralStringResource(R.plurals.changed_count, changed, changed)
                            },
                        value = if (pkg == active) stringResource(R.string.games_active_short) else null,
                        changed = pkg == active,
                        shape = groupShape(i == 0, i == keys.lastIndex),
                        onClick = { onOpen(pkg) },
                        modifier = rowModifier(pkg).alpha(if (installed) 1f else 0.6f),
                        leading = { AppIcon(entry?.icon) },
                    )
                }
            }
        }
        FooterText(stringResource(R.string.games_footer))
    }

    if (picking) {
        AppPickerDialog(
            title = stringResource(R.string.games_add),
            exclude = profiles.keys,
            onPick = { app ->
                GameProfiles.put(cr, app.packageName, GameProfile())
                onOpen(app.packageName)
            },
            onDismiss = { picking = false },
        )
    }
}

/** One setting of a game: a row opening a choice with "Don't change" first. */
private data class GameSetting<T>(
    val title: Int,
    val value: T?,
    val options: List<Choice<T?>>,
    val change: (GameProfile, T?) -> GameProfile,
)

/**
 * A game's page (design `GameProfilePage`): "N changed" in the header, each setting's value on the
 * right (teal with a dot when the game changes it), X resets the focused setting to Don't change,
 * L1 and R1 go to the previous and next game.
 */
@Composable
private fun GamePage(pkg: String, profile: GameProfile, games: List<String>) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val res = context.resources
    val iconPx = (40 * res.displayMetrics.density).toInt()
    val entry by
        produceState<AppEntry?>(null, pkg) {
            value = withContext(Dispatchers.IO) { Apps.entry(context, pkg, iconPx) }
        }
    var choosing by remember(pkg) { mutableStateOf<GameSetting<*>?>(null) }
    var confirmRemove by remember(pkg) { mutableStateOf(false) }
    val dontChange = stringResource(R.string.games_dont_change)
    val resetLabel = stringResource(R.string.hint_reset)

    fun <T> choices(vararg pairs: Pair<T, String>): List<Choice<T?>> =
        listOf(Choice<T?>(null, dontChange)) + pairs.map { Choice<T?>(it.first, it.second) }

    val settings: List<GameSetting<*>> =
        listOf(
            GameSetting(
                R.string.games_performance,
                profile.performance,
                choices(
                    *Labels.PROFILES.map { it to res.getString(Labels.profile(it)) }.toTypedArray()
                ),
            ) { p, v -> p.copy(performance = v) },
            GameSetting(
                R.string.games_fan,
                profile.fan,
                choices(
                    *Labels.FAN_MODES.map { it to res.getString(Labels.fanMode(it)) }.toTypedArray()
                ),
            ) { p, v -> p.copy(fan = v) },
            GameSetting(
                R.string.games_controller,
                profile.controller,
                choices(
                    ControllerFocus.FREE to res.getString(R.string.controller_follows_focus),
                    ControllerFocus.TOP to res.getString(R.string.controller_top),
                    ControllerFocus.BOTTOM to res.getString(R.string.controller_bottom),
                ),
            ) { p, v -> p.copy(controller = v) },
            GameSetting(
                R.string.games_layout,
                profile.layout,
                choices(
                    ControlsViewModel.LAYOUT_XBOX to res.getString(R.string.games_layout_xbox),
                    ControlsViewModel.LAYOUT_NINTENDO to
                        res.getString(R.string.games_layout_nintendo),
                    ControlsViewModel.LAYOUT_SWITCH to res.getString(R.string.games_layout_switch),
                ),
            ) { p, v -> p.copy(layout = v) },
            GameSetting(
                R.string.games_screens,
                profile.screens,
                choices(
                    ThorSettings.SCREEN_MODE_BOTH to res.getString(R.string.games_screens_both),
                    ThorSettings.SCREEN_MODE_TOP_ONLY to res.getString(R.string.games_screens_top),
                    ThorSettings.SCREEN_MODE_BOTTOM_ONLY to
                        res.getString(R.string.games_screens_bottom),
                ),
            ) { p, v -> p.copy(screens = v) },
            GameSetting(
                R.string.games_bottom_screen,
                profile.blankBottom?.takeIf { it },
                choices(true to res.getString(R.string.games_blank_bottom)),
            ) { p, v -> p.copy(blankBottom = v) },
            GameSetting(
                R.string.games_force_landscape,
                profile.forceLandscape,
                choices(
                    true to res.getString(R.string.games_on),
                    false to res.getString(R.string.games_off),
                ),
            ) { p, v -> p.copy(forceLandscape = v) },
            GameSetting(
                R.string.games_stick_lights,
                profile.stickLights,
                choices(
                    true to res.getString(R.string.games_on),
                    false to res.getString(R.string.games_off),
                ),
            ) { p, v -> p.copy(stickLights = v) },
            GameSetting(
                R.string.games_stats_overlay,
                profile.statsOverlay,
                choices(
                    ThorSettings.STATS_OFF to res.getString(R.string.stats_overlay_off),
                    ThorSettings.STATS_COMPACT to res.getString(R.string.stats_overlay_compact),
                    ThorSettings.STATS_STANDARD to res.getString(R.string.stats_overlay_standard),
                    ThorSettings.STATS_BOTTOM to res.getString(R.string.stats_overlay_bottom),
                ),
            ) { p, v -> p.copy(statsOverlay = v) },
            GameSetting(
                R.string.games_bypass,
                profile.bypass,
                choices(
                    true to res.getString(R.string.games_on),
                    false to res.getString(R.string.games_off),
                ),
            ) { p, v -> p.copy(bypass = v) },
            GameSetting(
                R.string.games_gyro,
                profile.gyro,
                choices(
                    ThorSettings.GYRO_OFF to res.getString(R.string.games_off),
                    ThorSettings.GYRO_HOLD to res.getString(R.string.games_gyro_hold),
                    ThorSettings.GYRO_ALWAYS to res.getString(R.string.games_gyro_always),
                ),
            ) { p, v -> p.copy(gyro = v) },
        )

    val changed = changedCount(profile)
    val gameLabel = stringResource(R.string.hint_game)
    val switchGame =
        Hint(listOf(PadButton.L1, PadButton.R1), gameLabel) { button ->
            if (games.size > 1) {
                val index = games.indexOf(pkg)
                val step = if (button == PadButton.L1) -1 else 1
                GamesSelection.editing = games[(index + step + games.size) % games.size]
            }
        }
    SubPage(
        title = entry?.label ?: pkg,
        onBack = { GamesSelection.editing = null },
        hints =
            pageHints(
                left = if (games.size > 1) listOf(switchGame) else emptyList(),
                select = stringResource(R.string.hint_change),
            ),
        leading = { AppIcon(entry?.icon) },
        subtitle =
            if (changed == 0) {
                stringResource(R.string.games_changes_nothing)
            } else {
                pluralStringResource(R.plurals.changed_count, changed, changed)
            },
        subtitleChanged = changed > 0,
    ) {
        FooterText(stringResource(R.string.games_footer))
        RowGroup {
            settings.forEachIndexed { i, setting ->
                val value =
                    setting.options.firstOrNull { it.value == setting.value }?.label ?: dontChange
                LinkRow(
                    title = stringResource(setting.title),
                    summary = null,
                    value = value,
                    changed = setting.value != null,
                    chevron = false,
                    shape = groupShape(i == 0, i == settings.lastIndex),
                    onClick = { choosing = setting },
                    focusHint =
                        if (setting.value != null) {
                            Hint(listOf(PadButton.X), resetLabel) {
                                @Suppress("UNCHECKED_CAST")
                                val s = setting as GameSetting<Any>
                                GameProfiles.update(cr, pkg) { s.change(it, null) }
                            }
                        } else {
                            null
                        },
                )
            }
        }

        FooterText(stringResource(R.string.games_layout_footer))

        LabeledGroup(label = stringResource(R.string.games_bottom_tools)) {
            LinkRow(
                title = stringResource(R.string.games_mirror),
                summary = null,
                value =
                    stringResource(
                        if (profile.mirror != null) R.string.games_on else R.string.games_mirror_off
                    ),
                changed = profile.mirror != null,
                shape = groupShape(true, profile.mirror == null),
                onClick = { MirrorActivity.pick(context, pkg, profile.mirror) },
            )
            if (profile.mirror != null) {
                LinkRow(
                    title = stringResource(R.string.games_mirror_remove),
                    summary = null,
                    chevron = false,
                    shape = groupShape(false, false),
                    onClick = { GameProfiles.update(cr, pkg) { it.copy(mirror = null) } },
                )
            }
            LinkRow(
                title = stringResource(R.string.games_mapping),
                summary = null,
                value =
                    if (profile.mapping.isEmpty()) {
                        stringResource(R.string.games_mapping_off)
                    } else {
                        pluralStringResource(
                            R.plurals.games_mapping_controls,
                            profile.mapping.size,
                            profile.mapping.size,
                        )
                    },
                changed = profile.mapping.isNotEmpty(),
                shape = groupShape(false, true),
                onClick = { MapperActivity.open(context, pkg) },
            )
        }
        FooterText(stringResource(R.string.games_tools_footer))
        // Last, away from the settings: it can't be undone.
        PillButton(
            text = stringResource(R.string.games_remove_action),
            onClick = { confirmRemove = true },
            kind = ButtonKind.Danger,
            modifier = Modifier.padding(top = 4.dp),
        )
    }

    choosing?.let { chosen ->
        @Suppress("UNCHECKED_CAST")
        val setting = chosen as GameSetting<Any>
        ChoiceDialog(
            title = stringResource(setting.title),
            options = setting.options,
            selected = setting.value,
            onSelect = { v -> GameProfiles.update(cr, pkg) { setting.change(it, v) } },
            onDismiss = { choosing = null },
        )
    }

    if (confirmRemove) {
        ThorDialog(
            onDismissRequest = { confirmRemove = false },
            title = stringResource(R.string.games_remove_title, entry?.label ?: pkg),
            buttons = {
                PillButton(
                    text = stringResource(R.string.dialog_cancel),
                    onClick = { confirmRemove = false },
                )
                PillButton(
                    text = stringResource(R.string.games_remove),
                    onClick = {
                        confirmRemove = false
                        GamesSelection.editing = null
                        GameProfiles.put(cr, pkg, null)
                    },
                    kind = ButtonKind.Danger,
                )
            },
        ) {
            DialogText(stringResource(R.string.games_remove_text))
        }
    }
}
