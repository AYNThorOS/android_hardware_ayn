/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.LinkRow
import org.thoros.center.ui.components.MinRowHeight
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.SubPageHeader
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.focusRing

/** The game whose profile editor is open in the Games pane, if any. Set by MainActivity too. */
object GamesSelection {
    var editing by mutableStateOf<String?>(null)
}

/** Per-game profiles: what changes while a game is in front. */
@Composable
fun GamesPane() {
    val context = LocalContext.current
    val cr = context.contentResolver
    val profiles by
        remember { GameProfiles.flow(cr) }.collectAsStateWithLifecycle(GameProfiles.load(cr))
    val editing = GamesSelection.editing
    BackHandler(enabled = editing != null) { GamesSelection.editing = null }
    // Kept while a game's page is shown, so Back returns to the same place in the list.
    val listScroll = rememberScrollState()

    if (editing != null) {
        ProfileEditor(editing, profiles[editing] ?: GameProfile())
    } else {
        GameList(profiles, listScroll)
    }
}

@Composable
private fun GameList(profiles: Map<String, GameProfile>, scrollState: ScrollState) {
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
    val activeLabel = entries.firstOrNull { it?.packageName == active }?.label

    PaneScaffold(scrollState = scrollState) {
        PaneHeader(
            title = stringResource(R.string.pane_games),
            trailing = activeLabel?.let { stringResource(R.string.games_active, it) },
        )
        PillButton(stringResource(R.string.games_add), { picking = true })
        if (profiles.isEmpty()) {
            ThorCard { FooterText(stringResource(R.string.games_empty)) }
        } else {
            RowGroup {
                val keys = profiles.keys.toList()
                keys.forEachIndexed { i, pkg ->
                    val entry = entries.getOrNull(i)
                    GameRow(
                        label = entry?.label ?: pkg,
                        icon = entry,
                        summary =
                            when {
                                entries.isNotEmpty() && entry == null ->
                                    stringResource(R.string.games_not_installed)
                                else -> profileSummary(profiles.getValue(pkg), pkg == active)
                            },
                        installed = entries.isEmpty() || entry != null,
                        active = pkg == active,
                        first = i == 0,
                        last = i == keys.lastIndex,
                        onClick = { GamesSelection.editing = pkg },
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
                GamesSelection.editing = app.packageName
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun GameRow(
    label: String,
    icon: AppEntry?,
    summary: String,
    installed: Boolean,
    active: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
) {
    val shape = groupShape(first, last)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .focusRing(shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = MinRowHeight)
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .alpha(if (installed) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(icon?.icon)
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            Box(
                Modifier.size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun profileSummary(p: GameProfile, active: Boolean): String {
    val context = LocalContext.current
    val res = context.resources
    val parts = buildList {
        if (active) add(res.getString(R.string.games_active_short))
        p.performance?.let { add(res.getString(Labels.profile(it))) }
        p.fan?.let { add(res.getString(R.string.games_summary_fan, res.getString(Labels.fanMode(it)))) }
        p.controller?.let { add(res.getString(R.string.games_summary_controller)) }
        p.screens?.let { add(res.getString(screensLabel(it))) }
        if (p.blankBottom == true) add(res.getString(R.string.games_blank_bottom))
        p.forceLandscape?.let { add(res.getString(R.string.games_summary_landscape)) }
        p.stickLights?.let { add(res.getString(R.string.games_summary_lights)) }
        if (p.mirror != null) add(res.getString(R.string.games_mirror))
        if (p.mapping.isNotEmpty()) add(res.getString(R.string.games_mapping))
    }
    return if (parts.isEmpty() || (active && parts.size == 1)) {
        joinSummary(res, parts + res.getString(R.string.games_changes_nothing))
    } else {
        joinSummary(res, parts)
    }
}

private fun screensLabel(mode: Int): Int =
    when (mode) {
        ThorSettings.SCREEN_MODE_TOP_ONLY -> R.string.games_screens_top
        ThorSettings.SCREEN_MODE_BOTTOM_ONLY -> R.string.games_screens_bottom
        else -> R.string.games_screens_both
    }

/** One editable setting of a profile: a row opening a choice with "Don't change" first. */
private data class ProfileSetting<T>(
    val title: Int,
    val value: T?,
    val options: List<Choice<T?>>,
    val apply: (GameProfile, T?) -> GameProfile,
)

@Composable
private fun ProfileEditor(pkg: String, profile: GameProfile) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val res = context.resources
    val iconPx = (40 * res.displayMetrics.density).toInt()
    val entry by
        produceState<AppEntry?>(null, pkg) {
            value = withContext(Dispatchers.IO) { Apps.entry(context, pkg, iconPx) }
        }
    var open by remember { mutableStateOf<ProfileSetting<*>?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    val dontChange = res.getString(R.string.games_dont_change)

    fun <T> choices(vararg pairs: Pair<T, String>): List<Choice<T?>> =
        listOf(Choice<T?>(null, dontChange)) + pairs.map { Choice<T?>(it.first, it.second) }

    val settings: List<ProfileSetting<*>> =
        listOf(
            ProfileSetting(
                R.string.games_performance,
                profile.performance,
                choices(*Labels.PROFILES.map { it to res.getString(Labels.profile(it)) }
                    .toTypedArray()),
            ) { p, v -> p.copy(performance = v) },
            ProfileSetting(
                R.string.games_fan,
                profile.fan,
                choices(*Labels.FAN_MODES.map { it to res.getString(Labels.fanMode(it)) }
                    .toTypedArray()),
            ) { p, v -> p.copy(fan = v) },
            ProfileSetting(
                R.string.games_controller,
                profile.controller,
                choices(
                    ControllerFocus.FREE to res.getString(R.string.controller_follows_focus),
                    ControllerFocus.TOP to res.getString(R.string.controller_top),
                    ControllerFocus.BOTTOM to res.getString(R.string.controller_bottom),
                ),
            ) { p, v -> p.copy(controller = v) },
            ProfileSetting(
                R.string.games_screens,
                profile.screens,
                choices(
                    ThorSettings.SCREEN_MODE_BOTH to res.getString(R.string.games_screens_both),
                    ThorSettings.SCREEN_MODE_TOP_ONLY to res.getString(R.string.games_screens_top),
                    ThorSettings.SCREEN_MODE_BOTTOM_ONLY to
                        res.getString(R.string.games_screens_bottom),
                ),
            ) { p, v -> p.copy(screens = v) },
            ProfileSetting(
                R.string.games_bottom_screen,
                profile.blankBottom?.takeIf { it },
                choices(true to res.getString(R.string.games_blank_bottom)),
            ) { p, v -> p.copy(blankBottom = v) },
            ProfileSetting(
                R.string.games_force_landscape,
                profile.forceLandscape,
                choices(
                    true to res.getString(R.string.games_on),
                    false to res.getString(R.string.games_off),
                ),
            ) { p, v -> p.copy(forceLandscape = v) },
            ProfileSetting(
                R.string.games_stick_lights,
                profile.stickLights,
                choices(
                    true to res.getString(R.string.games_on),
                    false to res.getString(R.string.games_off),
                ),
            ) { p, v -> p.copy(stickLights = v) },
        )

    PaneScaffold {
        SubPageHeader(
            title = entry?.label ?: pkg,
            onBack = { GamesSelection.editing = null },
            leading = { AppIcon(entry?.icon) },
        )
        FooterText(stringResource(R.string.games_footer))
        RowGroup {
            settings.forEachIndexed { i, setting ->
                val summary =
                    setting.options.firstOrNull { it.value == setting.value }?.label ?: dontChange
                LinkRow(
                    title = stringResource(setting.title),
                    summary = summary,
                    shape = groupShape(i == 0, i == settings.lastIndex),
                    onClick = { open = setting },
                    // The settings this game changes stand out from the ones it leaves alone.
                    summaryHighlighted = setting.value != null,
                )
            }
        }
        SectionTitle(stringResource(R.string.games_bottom_tools))
        RowGroup {
            LinkRow(
                title = stringResource(R.string.games_mirror),
                summary =
                    stringResource(
                        if (profile.mirror != null) R.string.games_mirror_on
                        else R.string.games_mirror_off
                    ),
                shape = groupShape(true, profile.mirror == null),
                onClick = { MirrorActivity.pick(context, pkg, profile.mirror) },
                summaryHighlighted = profile.mirror != null,
            )
            if (profile.mirror != null) {
                LinkRow(
                    title = stringResource(R.string.games_mirror_remove),
                    summary = null,
                    shape = groupShape(false, false),
                    onClick = { GameProfiles.update(cr, pkg) { it.copy(mirror = null) } },
                )
            }
            LinkRow(
                title = stringResource(R.string.games_mapping),
                summary =
                    if (profile.mapping.isEmpty()) stringResource(R.string.games_mapping_off)
                    else res.getQuantityString(
                        R.plurals.games_mapping_controls,
                        profile.mapping.size,
                        profile.mapping.size,
                    ),
                shape = groupShape(false, true),
                onClick = { MapperActivity.open(context, pkg) },
                summaryHighlighted = profile.mapping.isNotEmpty(),
            )
        }
        FooterText(stringResource(R.string.games_tools_footer))
        // Last, away from the settings: it can't be undone.
        PillButton(
            text = stringResource(R.string.games_remove_action),
            onClick = { confirmRemove = true },
            outlined = true,
        )
    }

    @Suppress("UNCHECKED_CAST")
    (open as ProfileSetting<Any>?)?.let { setting ->
        ChoiceDialog(
            title = stringResource(setting.title),
            options = setting.options,
            selected = setting.value,
            onSelect = { v -> GameProfiles.update(cr, pkg) { setting.apply(it, v) } },
            onDismiss = { open = null },
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.games_remove_title, entry?.label ?: pkg)) },
            text = { Text(stringResource(R.string.games_remove_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        GamesSelection.editing = null
                        GameProfiles.put(cr, pkg, null)
                    },
                    modifier = Modifier.focusRing(ThorShapes.Pill),
                ) {
                    Text(stringResource(R.string.games_remove))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmRemove = false },
                    modifier = Modifier.focusRing(ThorShapes.Pill),
                ) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}
